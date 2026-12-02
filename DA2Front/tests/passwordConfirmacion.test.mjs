import test from 'node:test';
import assert from 'node:assert/strict';
import { confirmarCambioPassword } from '../src/configuracion/confirmacionPassword.js';
import { cambiarPassword, cerrarSesionPorPassword } from '../src/configuracion/password.js';
import { actualizarMiPassword } from '../api/usuariosApi.js';

const datos = () => ({ passwordActual: 'anterior-ficticia', passwordNuevo: 'nueva-ficticia', confirmacionPassword: 'nueva-ficticia' });
const diferida = () => {
  let resolver;
  const promesa = new Promise(resolve => { resolver = resolve; });
  return { promesa, resolver };
};

function entorno() {
  const previos = Object.fromEntries(['fetch', 'localStorage', 'window'].map(k => [k, Object.getOwnPropertyDescriptor(globalThis, k)]));
  const almacen = new Map([
    ['logired_user', JSON.stringify({ id: 7 })], ['logired_session_id', 'sesion-ficticia'],
    ['logired_token', 'access-ficticio'], ['logired_refresh_token', 'refresh-ficticio'], ['ajeno', 'conservar'],
  ]);
  Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: {
    getItem: k => almacen.get(k) ?? null, setItem: (k, v) => almacen.set(k, v), removeItem: k => almacen.delete(k),
  } });
  Object.defineProperty(globalThis, 'window', { configurable: true, value: { dispatchEvent: () => {} } });
  const peticiones = [];
  globalThis.fetch = async (url, opciones) => {
    peticiones.push({ url, opciones });
    return new Response(null, { status: 204 });
  };
  return { almacen, peticiones, restaurar() {
    for (const [k, v] of Object.entries(previos)) {
      if (v) Object.defineProperty(globalThis, k, v); else delete globalThis[k];
    }
  } };
}

function operacion(dialogo, control = { current: false }) {
  let formulario = datos();
  let cierres = 0;
  const estados = [];
  return {
    control, estados, formulario: () => formulario, cierres: () => cierres,
    parametros: {
      datos: formulario, dialogo, control, onEstado: estado => estados.push(estado),
      ejecutar: () => cambiarPassword(formulario, actualizarMiPassword,
        () => { formulario = { passwordActual: '', passwordNuevo: '', confirmacionPassword: '' }; },
        () => { cierres++; return cerrarSesionPorPassword(7, 'sesion-ficticia'); }),
    },
  };
}

test('formulario inválido no abre confirmación ni envía PATCH', async () => {
  let dialogos = 0, solicitudes = 0;
  const control = { current: false };
  await assert.rejects(confirmarCambioPassword({
    datos: { ...datos(), confirmacionPassword: 'distinta' }, control,
    dialogo: { fire: async () => { dialogos++; } }, ejecutar: async () => { solicitudes++; },
    onEstado: () => {},
  }), error => Boolean(error.campos?.confirmacionPassword));
  assert.equal(dialogos, 0); assert.equal(solicitudes, 0); assert.equal(control.current, false);
});

for (const dismiss of ['cancel', 'esc']) {
  test(`${dismiss}: conserva el formulario y la sesión sin PATCH`, async () => {
    const e = entorno();
    try {
      const op = operacion({ fire: async () => ({ isConfirmed: false, dismiss }) });
      const original = { ...op.formulario() };
      assert.deepEqual(await confirmarCambioPassword(op.parametros), { cancelado: true });
      assert.equal(e.peticiones.length, 0); assert.equal(op.cierres(), 0);
      assert.ok(JSON.stringify(op.formulario()) === JSON.stringify(original));
      assert.equal(e.almacen.has('logired_token'), true);
      assert.deepEqual(op.estados, ['confirmando', 'reposo']);
    } finally { e.restaurar(); }
  });
}

test('confirmar envía exactamente un PATCH; 204 limpia campos y cierra la sesión', async () => {
  const e = entorno();
  try {
    const decision = diferida();
    const op = operacion({ fire: () => decision.promesa });
    const pendiente = confirmarCambioPassword(op.parametros);
    assert.equal(e.peticiones.length, 0); assert.equal(op.cierres(), 0);
    decision.resolver({ isConfirmed: true });
    const resultado = await pendiente;
    assert.equal(resultado.confirmado, true); assert.equal(resultado.resultado.sesionCerrada, true);
    assert.equal(e.peticiones.length, 1);
    assert.ok(e.peticiones[0].url.endsWith('/usuarios/me/password'));
    assert.equal(e.peticiones[0].opciones.method, 'PATCH');
    assert.equal(op.cierres(), 1); assert.ok(Object.values(op.formulario()).every(v => v === ''));
    assert.deepEqual([...e.almacen.keys()], ['ajeno']);
    assert.deepEqual(op.estados, ['confirmando', 'procesando', 'reposo']);
  } finally { e.restaurar(); }
});

test('doble clic mientras el diálogo o PATCH están pendientes no duplica operaciones', async () => {
  const e = entorno();
  try {
    const decision = diferida(), respuesta = diferida(), inicio = diferida();
    let dialogos = 0, solicitudes = 0;
    globalThis.fetch = async () => { solicitudes++; inicio.resolver(); return respuesta.promesa; };
    const op = operacion({ fire: () => { dialogos++; return decision.promesa; } });
    const primera = confirmarCambioPassword(op.parametros);
    assert.deepEqual(await confirmarCambioPassword(op.parametros), { omitido: true });
    decision.resolver({ isConfirmed: true }); await inicio.promesa;
    assert.deepEqual(await confirmarCambioPassword(op.parametros), { omitido: true });
    assert.equal(dialogos, 1); assert.equal(solicitudes, 1); assert.equal(op.cierres(), 0);
    assert.equal(op.control.current, true);
    respuesta.resolver(new Response(null, { status: 204 })); await primera;
    assert.equal(op.cierres(), 1); assert.equal(op.control.current, false);
  } finally { e.restaurar(); }
});

test('errores de API no cierran sesión ni producen resultado confirmado; tampoco renuevan o repiten', async () => {
  const e = entorno();
  try {
    for (const status of [400, 401, 403, 429, 500]) {
      let llamadas = 0;
      globalThis.fetch = async () => { llamadas++; return new Response(JSON.stringify({ message: 'Error de prueba' }), { status }); };
      const op = operacion({ fire: async () => ({ isConfirmed: true }) });
      await assert.rejects(confirmarCambioPassword(op.parametros), error => error.status === status);
      assert.equal(llamadas, 1); assert.equal(op.cierres(), 0);
      assert.equal(e.almacen.has('logired_token'), true); assert.equal(op.control.current, false);
      assert.equal(op.estados.at(-1), 'reposo');
    }
  } finally { e.restaurar(); }
});

test('diálogo reutiliza foco de cancelación, retorno de foco, Escape y clases de ambos temas sin mostrar credenciales', async () => {
  const op = operacion({ fire: async opciones => {
    assert.equal(opciones.title, 'Confirmar cambio de contraseña');
    assert.equal(opciones.cancelButtonText, 'Cancelar'); assert.equal(opciones.confirmButtonText, 'Confirmar cambio');
    assert.equal(opciones.focusCancel, true); assert.equal(opciones.returnFocus, true);
    assert.equal(opciones.allowEscapeKey, true); assert.equal(opciones.allowOutsideClick, false);
    assert.equal(opciones.showCancelButton, true); assert.equal(opciones.buttonsStyling, false);
    assert.equal(opciones.customClass.popup, 'config-password-confirm');
    for (const valor of Object.values(datos())) assert.ok(!JSON.stringify(opciones).includes(valor));
    assert.equal('html' in opciones, false); assert.equal('input' in opciones, false);
    return { isConfirmed: false };
  } });
  await confirmarCambioPassword(op.parametros);
});

test('un error al abrir el diálogo libera el control sin ejecutar ni cerrar sesión', async () => {
  const op = operacion({ fire: async () => { throw new Error('Diálogo no disponible'); } });
  await assert.rejects(confirmarCambioPassword(op.parametros), /Diálogo no disponible/);
  assert.equal(op.cierres(), 0); assert.equal(op.control.current, false);
  assert.deepEqual(op.estados, ['confirmando', 'reposo']);
});
