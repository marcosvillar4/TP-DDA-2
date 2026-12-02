import test from 'node:test';
import assert from 'node:assert/strict';
import { cambiosPerfil, datosEditables, guardarPerfil, mensajeErrorPerfil, sincronizarPerfilEnSesion, validarPerfil } from '../src/configuracion/perfil.js';
import { PERMISOS_RUTA, resolverAccesoRuta } from '../src/layout/routePermissions.js';

const perfil = { id: 7, nombre: 'Ana', apellido: 'Prueba', telefono: '000', email: 'persona@perfil.invalid', rol: 'COMERCIO', tema: 'OSCURO' };

test('solo envia los cambios autorizados y conserva un telefono legacy no editado', () => {
  const cambios = cambiosPerfil({ ...datosEditables(perfil), nombre: '  María José  ', rol: 'ADMIN' }, perfil);
  assert.deepEqual(cambios, { nombre: 'María José' });
  assert.deepEqual(validarPerfil(cambios), {});
  assert.deepEqual(cambiosPerfil(datosEditables(perfil), perfil), {});
  assert.deepEqual(datosEditables(null), { nombre: '', apellido: '', telefono: '' });
});

test('valida nombres internacionales, limites y telefonos con formato permitido', () => {
  for (const nombre of ['Álex', 'María José', "O'Connor", 'Ana-María', 'a'.repeat(100)]) {
    assert.deepEqual(validarPerfil({ nombre }), {});
  }
  assert.deepEqual(validarPerfil({ telefono: '+54 (11) 5555-9876' }), {});
  for (const [campo, valor] of [['nombre', ''], ['apellido', '   '], ['nombre', '<img src=x>'],
    ['apellido', 'Prueba123'], ['nombre', 'a'.repeat(101)], ['telefono', '123456'],
    ['telefono', '1234567890123456'], ['telefono', 'abc55551234'], ['telefono', '11+55551234'],
    ['telefono', '1' + ' '.repeat(24) + '234567'], ['rol', 'ADMIN'], ['nombre', null]]) {
    assert.ok(validarPerfil({ [campo]: valor })[campo], campo);
  }
});

test('guardar espera la confirmacion del backend antes de sincronizar la sesion', async () => {
  let confirmar;
  const confirmacion = new Promise((resolve) => { confirmar = resolve; });
  let sincronizaciones = 0;
  const guardado = guardarPerfil({ nombre: 'María' }, async (body) => {
    assert.deepEqual(body, { nombre: 'María' });
    return confirmacion;
  }, () => { sincronizaciones++; return true; });
  assert.equal(sincronizaciones, 0);
  confirmar({ ...perfil, nombre: 'María' });
  const resultado = await guardado;
  assert.equal(resultado.usuario.nombre, 'María');
  assert.equal(resultado.sesionActualizada, true);
  assert.equal(sincronizaciones, 1);
});

for (const historico of ['nombre', 'apellido', 'telefono']) {
  test(`guardar admite ${historico} histórico NULL si no fue editado`, async () => {
    const original = { ...perfil, [historico]: null };
    const campoEditado = historico === 'nombre' ? 'apellido' : 'nombre';
    const cambios = cambiosPerfil({ ...datosEditables(original), [campoEditado]: 'Actualizado' }, original);
    let sincronizaciones = 0;
    const resultado = await guardarPerfil(cambios, async body => {
      assert.deepEqual(body, { [campoEditado]: 'Actualizado' });
      return { ...original, ...body };
    }, usuario => {
      sincronizaciones++;
      assert.equal(usuario[historico], null);
      return true;
    });
    assert.equal(resultado.usuario[historico], null);
    assert.equal(resultado.usuario[campoEditado], 'Actualizado');
    assert.equal(resultado.sesionActualizada, true);
    assert.equal(sincronizaciones, 1);
    assert.equal(original[historico], null);
  });
}

test('varios NULL historicos se conservan sin enviarlos como cadenas vacias', async () => {
  const original = { ...perfil, nombre: null, apellido: null, telefono: null };
  const cambios = cambiosPerfil({ ...datosEditables(original), nombre: 'Actualizado' }, original);
  const resultado = await guardarPerfil(cambios, async body => {
    assert.deepEqual(body, { nombre: 'Actualizado' });
    return { ...original, ...body };
  }, () => true);
  assert.equal(resultado.usuario.apellido, null);
  assert.equal(resultado.usuario.telefono, null);
  assert.deepEqual(cambiosPerfil(datosEditables(resultado.usuario), resultado.usuario), {});
});

test('respuestas incompletas, tipos invalidos o cambios no confirmados no anuncian exito', async () => {
  const respuesta = { ...perfil, nombre: 'Actualizado' };
  const incompleta = { ...respuesta }; delete incompleta.telefono;
  let sincronizaciones = 0;
  for (const usuario of [null, {}, { ...respuesta, id: null }, incompleta,
    { ...respuesta, telefono: 1234567 }, { ...respuesta, apellido: false },
    { ...respuesta, nombre: null }, { ...respuesta, nombre: '' },
    { ...respuesta, nombre: 'Otro' }]) {
    await assert.rejects(guardarPerfil({ nombre: 'Actualizado' }, async () => usuario,
      () => { sincronizaciones++; }), /no confirmó/);
  }
  assert.equal(sincronizaciones, 0);
});

test('la compatibilidad con NULL historico no permite enviarlo ni relaja campos editados', async () => {
  let llamadas = 0;
  for (const cambios of [{ nombre: null }, { apellido: null }, { telefono: null },
    { nombre: '' }, { apellido: '   ' }, { telefono: '123' }]) {
    await assert.rejects(guardarPerfil(cambios, async () => { llamadas++; }), /Revisá/);
  }
  assert.equal(llamadas, 0);
});

test('errores HTTP o respuestas sin perfil confirmado no producen sincronizacion ni exito', async () => {
  let sincronizaciones = 0;
  const sync = () => { sincronizaciones++; };
  for (const status of [400, 401, 403, 404, 409, 500]) {
    const error = Object.assign(new Error('Detalle del servidor'), { status });
    await assert.rejects(guardarPerfil({ nombre: 'María' }, async () => { throw error; }, sync), error);
    assert.ok(mensajeErrorPerfil(error));
  }
  await assert.rejects(guardarPerfil({ nombre: 'María' }, async () => null, sync), /no confirmó/);
  await assert.rejects(guardarPerfil({ nombre: 'María' }, async () => { throw new Error('Sin conexión'); }, sync), /Sin conexión/);
  assert.equal(sincronizaciones, 0);
  assert.equal(mensajeErrorPerfil({ status: 400, message: 'nombre: inválido' }), 'nombre: inválido');
  assert.match(mensajeErrorPerfil({ status: 401 }), /sesión/);
});

test('no llama a la API con campos invalidos, ajenos o sin cambios', async () => {
  let llamadas = 0;
  for (const cambios of [{}, { nombre: '<script>' }, { email: 'otra@perfil.invalid' }]) {
    await assert.rejects(guardarPerfil(cambios, async () => { llamadas++; }));
  }
  assert.equal(llamadas, 0);
});

test('distingue persistencia confirmada de un fallo de sincronizacion local', async () => {
  const resultado = await guardarPerfil({ nombre: 'María' }, async () => ({ ...perfil, nombre: 'María' }), () => false);
  assert.equal(resultado.usuario.nombre, 'María');
  assert.equal(resultado.sesionActualizada, false);
});

test('sincroniza solo nombres de la misma sesion, preservando tema y tokens', () => {
  const anteriorStorage = Object.getOwnPropertyDescriptor(globalThis, 'localStorage');
  const anteriorWindow = Object.getOwnPropertyDescriptor(globalThis, 'window');
  const datos = new Map([['logired_user', JSON.stringify(perfil)], ['logired_token', 'fixture-token-no-real']]);
  const eventos = [];
  try {
    Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: {
      getItem: (key) => datos.get(key) ?? null, setItem: (key, value) => datos.set(key, value),
    } });
    Object.defineProperty(globalThis, 'window', { configurable: true, value: { dispatchEvent: (e) => eventos.push(e.type) } });
    assert.equal(sincronizarPerfilEnSesion({ ...perfil, nombre: 'María', tema: 'CLARO' }), true);
    assert.equal(JSON.parse(datos.get('logired_user')).nombre, 'María');
    assert.equal(JSON.parse(datos.get('logired_user')).tema, 'OSCURO');
    assert.equal(datos.get('logired_token'), 'fixture-token-no-real');
    assert.deepEqual(eventos, ['logired:usuario-actualizado']);
    assert.equal(sincronizarPerfilEnSesion({ ...perfil, id: 8 }), false);
    datos.delete('logired_user');
    assert.equal(sincronizarPerfilEnSesion(perfil), false);
    datos.set('logired_user', '{');
    assert.equal(sincronizarPerfilEnSesion(perfil), false);
  } finally {
    if (anteriorStorage) Object.defineProperty(globalThis, 'localStorage', anteriorStorage); else delete globalThis.localStorage;
    if (anteriorWindow) Object.defineProperty(globalThis, 'window', anteriorWindow); else delete globalThis.window;
  }
});

test('Configuracion esta habilitada para los cuatro roles y exige sesion', () => {
  for (const rol of ['ADMIN', 'COMERCIO', 'DEPOSITO', 'REPARTIDOR']) {
    assert.equal(resolverAccesoRuta({ rol }, PERMISOS_RUTA['/configuracion']).permitido, true);
  }
  assert.equal(resolverAccesoRuta(null, PERMISOS_RUTA['/configuracion']).permitido, false);
});
