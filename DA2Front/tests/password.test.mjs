import test from 'node:test';
import assert from 'node:assert/strict';
import { cambiarPassword, cerrarSesionPorPassword, passwordVacia, validarCambioPassword } from '../src/configuracion/password.js';
import { actualizarMiPassword } from '../api/usuariosApi.js';
import { request } from '../api/httpClient.js';

const original = 'anterior-ficticia-de-test';
const nueva = 'nueva-ficticia-de-test';
const datos = () => ({ passwordActual: original, passwordNuevo: nueva, confirmacionPassword: nueva });

function entorno() {
  const previos = Object.fromEntries(['fetch', 'localStorage', 'window'].map(k => [k, Object.getOwnPropertyDescriptor(globalThis, k)]));
  const almacen = new Map([
    ['logired_user', JSON.stringify({ id: 7, tema: 'OSCURO' })],
    ['logired_token', 'access-ficticio'], ['logired_refresh_token', 'refresh-ficticio'],
    ['ajeno', 'conservar'],
  ]);
  const eventos = [];
  Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: {
    getItem: k => almacen.get(k) ?? null,
    setItem: (k,v) => almacen.set(k,v), removeItem: k => almacen.delete(k),
  } });
  Object.defineProperty(globalThis, 'window', { configurable: true, value: { dispatchEvent: e => eventos.push(e.type) } });
  return { almacen, eventos, restaurar() {
    for (const [k,v] of Object.entries(previos)) {
      if (v) Object.defineProperty(globalThis, k, v); else delete globalThis[k];
    }
  } };
}

test('politica nueva: minimo y maximo UTF-8; actual legacy no se recorta ni hereda el minimo', () => {
  assert.deepEqual(validarCambioPassword(datos()), {});
  for (const actual of ['', 'x', ' ', '  anterior  ']) {
    assert.deepEqual(validarCambioPassword({ ...datos(), passwordActual: actual }), {});
  }
  for (const valor of ['a'.repeat(8), 'a'.repeat(72), 'é'.repeat(36), '\u00a0'.repeat(8)]) {
    assert.deepEqual(validarCambioPassword({ ...datos(), passwordNuevo: valor, confirmacionPassword: valor }), {});
  }
  for (const valor of ['a'.repeat(7), 'a'.repeat(73), 'é'.repeat(37), ' '.repeat(8), '\u2003'.repeat(8)]) {
    assert.ok(validarCambioPassword({ ...datos(), passwordNuevo: valor }).passwordNuevo);
  }
  assert.ok(validarCambioPassword({ ...datos(), confirmacionPassword: 'distinta' }).confirmacionPassword);
  assert.ok(validarCambioPassword({ ...datos(), passwordNuevo: original }).passwordNuevo);
});

test('solo un 204 confirmado permite limpiar campos, cerrar sesion y comunicar el exito', async () => {
  let confirmar;
  const respuesta = new Promise(resolve => { confirmar = resolve; });
  let campos = datos(); const orden = [];
  const pendiente = cambiarPassword(campos, async body => {
    assert.ok(Object.keys(body).sort().join(',') === 'confirmacionPassword,passwordActual,passwordNuevo');
    assert.ok(body.passwordActual === original && body.passwordNuevo === nueva);
    return respuesta;
  }, () => { campos = passwordVacia(); orden.push('limpiar'); }, () => { orden.push('cerrar'); return true; });
  assert.equal(orden.length, 0);
  confirmar(null);
  assert.equal((await pendiente).sesionCerrada, true);
  assert.ok(Object.values(campos).every(v => v === ''));
  assert.deepEqual(orden, ['limpiar', 'cerrar']);
});

test('cancelar usa datos vacios; errores no cierran sesion ni se anuncian como exito', async () => {
  assert.ok(Object.values(passwordVacia()).every(v => v === ''));
  let cierres = 0;
  for (const status of [400, 401, 403, 429, 500]) {
    await assert.rejects(cambiarPassword(datos(), async () => {
      throw Object.assign(new Error('Error sanitizado'), { status });
    }, () => {}, () => { cierres++; }), e => e.status === status);
  }
  await assert.rejects(cambiarPassword(datos(), async () => ({}), () => {}, () => { cierres++; }), /no confirmó/);
  assert.equal(cierres, 0);
  let llamadas = 0;
  await assert.rejects(cambiarPassword({ ...datos(), passwordNuevo: 'corta' }, async () => { llamadas++; }));
  assert.equal(llamadas, 0);
});

test('limpia solo sesion de la cuenta autorizada, no guarda passwords ni altera otras claves', () => {
  const e = entorno();
  try {
    assert.equal(cerrarSesionPorPassword(8), false);
    assert.ok(e.almacen.has('logired_token'));
    assert.equal(cerrarSesionPorPassword(7), true);
    assert.deepEqual([...e.almacen.keys()], ['ajeno']);
    assert.deepEqual(e.eventos, ['logired:usuario-actualizado']);
  } finally { e.restaurar(); }
});

test('API real: PATCH propio exige 204 y no refresca ni repite solicitudes sensibles', async () => {
  const e = entorno();
  try {
    for (const status of [200, 400, 401, 403, 429, 500, 204]) {
      let llamadas = 0;
      globalThis.fetch = async (url, opciones) => {
        llamadas++;
        assert.ok(url.endsWith('/usuarios/me/password'));
        assert.equal(opciones.method, 'PATCH');
        assert.ok(opciones.headers.Authorization === 'Bearer access-ficticio');
        assert.ok(JSON.parse(opciones.body).passwordNuevo === nueva);
        assert.equal('expectedStatus' in opciones, false);
        assert.equal('retryUnauthorized' in opciones, false);
        return new Response(status === 204 ? null : JSON.stringify({ message: 'Error sanitizado' }), { status });
      };
      if (status === 204) assert.equal(await actualizarMiPassword(datos()), null);
      else await assert.rejects(actualizarMiPassword(datos()));
      assert.equal(llamadas, 1);
      assert.ok(e.almacen.has('logired_refresh_token'));
    }
  } finally { e.restaurar(); }
});

test('error de red no limpia sesion ni produce exito', async () => {
  const e=entorno();
  try {
    globalThis.fetch=async () => { throw new Error('Red simulada'); };
    await assert.rejects(actualizarMiPassword(datos()), /No se pudo conectar/);
    assert.ok(e.almacen.has('logired_token'));
  } finally { e.restaurar(); }
});

test('un refresh en vuelo no puede recrear la sesion despues de cerrarla', async () => {
  const e=entorno();
  try {
    let completar, inicio;
    const iniciado=new Promise(resolve=>{inicio=resolve;});
    globalThis.fetch=async url => {
      if(url.endsWith('/auth/refresh')) {
        inicio();
        return new Promise(resolve=>{completar=()=>resolve(new Response(JSON.stringify({token:'nuevo-ficticio',refreshToken:'rotado-ficticio'}),{status:200}));});
      }
      return new Response('{}',{status:401});
    };
    const pendiente=request('/usuarios/me');
    await iniciado;
    assert.equal(cerrarSesionPorPassword(7), true);
    completar();
    await assert.rejects(pendiente,e=>e.status===401);
    assert.equal(e.almacen.has('logired_token'),false);
    assert.equal(e.almacen.has('logired_refresh_token'),false);
  } finally { e.restaurar(); }
});

test('dos respuestas 401 concurrentes comparten una sola rotacion de refresh', async () => {
  const e=entorno();
  try {
    let completar, inicio, renovaciones=0;
    const iniciado=new Promise(resolve=>{inicio=resolve;});
    globalThis.fetch=async (url, opciones) => {
      if(url.endsWith('/auth/refresh')) {
        renovaciones++; inicio();
        return new Promise(resolve=>{completar=()=>resolve(new Response(JSON.stringify({token:'renovado-ficticio',refreshToken:'rotado-ficticio'}),{status:200}));});
      }
      return opciones.headers.Authorization==='Bearer renovado-ficticio'
        ? new Response('{}',{status:200}) : new Response('{}',{status:401});
    };
    const primera=request('/usuarios/me'); const segunda=request('/usuarios/me');
    await iniciado;
    // Las dos respuestas iniciales ya estan disponibles antes de resolver el refresh.
    await new Promise(resolve=>setImmediate(resolve));
    completar(); await Promise.all([primera,segunda]); assert.equal(renovaciones,1);
  } finally { e.restaurar(); }
});
