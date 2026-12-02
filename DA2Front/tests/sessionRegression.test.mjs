import test from 'node:test';
import assert from 'node:assert/strict';
import { request } from '../api/httpClient.js';
import { cerrarSesionPorPassword } from '../src/configuracion/password.js';
import { capturarSesion, guardarSesionLogin, limpiarSesionLocal } from '../api/session.js';

function entorno() {
  const previos=Object.fromEntries(['fetch','localStorage','window'].map(k=>[k,Object.getOwnPropertyDescriptor(globalThis,k)]));
  const datos=new Map([['logired_user',JSON.stringify({id:101})],['logired_token','access-A-ficticio'],
    ['logired_refresh_token','refresh-A-ficticio'],['logired_session_id','contexto-A'],['dato-ajeno','conservar']]);
  const storage={getItem:k=>datos.get(k)??null,setItem:(k,v)=>datos.set(k,v),removeItem:k=>datos.delete(k)};
  Object.defineProperty(globalThis,'localStorage',{configurable:true,value:storage});
  Object.defineProperty(globalThis,'window',{configurable:true,value:{dispatchEvent:()=>true}});
  return {datos,storage,restaurar(){for(const [k,v] of Object.entries(previos)){
    if(v)Object.defineProperty(globalThis,k,v);else delete globalThis[k];
  }}};
}

for(const mismaCuenta of [false,true]) {
  test(`401 pendiente no renueva ni reintenta tras ${mismaCuenta?'nuevo login de la misma cuenta':'cambio de cuenta'}`,async()=>{
    const e=entorno();
    try {
      let responder,empezar; const inicio=new Promise(r=>{empezar=r;}); let llamadas=0;
      globalThis.fetch=async()=>{
        llamadas++;
        if(llamadas===1){empezar();return new Promise(r=>{responder=()=>r(new Response('{}',{status:401}));});}
        return new Response(JSON.stringify({token:'access-nuevo-ficticio',refreshToken:'refresh-nuevo-ficticio'}),{status:200});
      };
      const pendiente=request('/usuarios/me',{method:'PATCH',body:JSON.stringify({nombre:'Ficticio'})});
      const rechazo=assert.rejects(pendiente,err=>err.code==='SESSION_CHANGED');
      await inicio;
      e.datos.set('logired_user',JSON.stringify({id:mismaCuenta?101:202}));
      e.datos.set('logired_token','access-B-ficticio');e.datos.set('logired_refresh_token','refresh-B-ficticio');
      e.datos.set('logired_session_id','contexto-B');responder();await rechazo;
      assert.equal(llamadas,1);
      assert.ok(e.datos.get('logired_token')==='access-B-ficticio');
    } finally {e.restaurar();}
  });
}

test('refresh pendiente no sobrescribe un nuevo login de la misma cuenta aunque coincidan los tokens',async()=>{
  const e=entorno();
  try {
    let responder,empezar; const inicio=new Promise(r=>{empezar=r;});
    globalThis.fetch=async url=>{
      if(url.endsWith('/auth/refresh')){empezar();return new Promise(r=>{
        responder=()=>r(new Response(JSON.stringify({token:'respuesta-vieja',refreshToken:'respuesta-refresh-vieja'}),{status:200}));
      });}
      return new Response('{}',{status:401});
    };
    const pendiente=request('/usuarios/me');const rechazo=assert.rejects(pendiente,err=>err.code==='SESSION_CHANGED');
    await inicio;e.datos.set('logired_session_id','nuevo-contexto-misma-cuenta');responder();await rechazo;
    assert.ok(e.datos.get('logired_token')==='access-A-ficticio');
  } finally {e.restaurar();}
});

test('JSON de perfil corrupto no impide limpiar credenciales ni conserva marcadores de sesion',()=>{
  const e=entorno();
  try {
    e.datos.set('logired_user','{');assert.equal(cerrarSesionPorPassword(101),true);
    assert.deepEqual([...e.datos.keys()],['dato-ajeno']);
  } finally {e.restaurar();}
});

test('un error al leer el perfil no impide intentar todas las eliminaciones',()=>{
  const e=entorno();
  try {
    e.storage.getItem=k=>{if(k==='logired_user')throw new Error('Lectura simulada');return e.datos.get(k)??null;};
    assert.equal(cerrarSesionPorPassword(101),true);assert.deepEqual([...e.datos.keys()],['dato-ajeno']);
  } finally {e.restaurar();}
});

test('una eliminacion fallida no impide borrar las demas claves y se informa limpieza incompleta',()=>{
  const e=entorno();
  try {
    e.storage.removeItem=k=>{if(k==='logired_refresh_token')throw new Error('Eliminación simulada');e.datos.delete(k);};
    assert.equal(cerrarSesionPorPassword(101),false);
    assert.equal(e.datos.has('logired_token'),false);assert.equal(e.datos.has('logired_user'),false);
    assert.equal(e.datos.has('logired_session_id'),false);assert.equal(e.datos.get('dato-ajeno'),'conservar');
  } finally {e.restaurar();}
});

test('un 204 pendiente no cierra una sesion nueva de la misma cuenta',()=>{
  const e=entorno();
  try {
    e.datos.set('logired_session_id','contexto-nuevo');
    assert.equal(cerrarSesionPorPassword(101,'contexto-A'),false);
    assert.ok(e.datos.has('logired_token'));
  } finally {e.restaurar();}
});

test('logout y login reales generan contexto nuevo aun con misma cuenta y tokens iguales',()=>{
  const e=entorno();
  try {
    const data={id:101,token:'access-ficticio',refreshToken:'refresh-ficticio',tema:'OSCURO'};
    guardarSesionLogin(data);const anterior=capturarSesion();
    assert.equal(limpiarSesionLocal(),true);guardarSesionLogin(data);const actual=capturarSesion();
    assert.equal(anterior.usuarioId,actual.usuarioId);assert.notEqual(anterior.contexto,actual.contexto);
    assert.ok(anterior.token===actual.token);
    assert.equal(cerrarSesionPorPassword(101,anterior.contexto),false);
  } finally {e.restaurar();}
});

test('un 401 tardio dentro de la misma sesion usa la renovacion ya confirmada sin rotar dos veces',async()=>{
  const e=entorno();
  try {
    let tardio;let refreshes=0;let respuestas=0;
    globalThis.fetch=async(url,opciones)=>{
      if(url.endsWith('/auth/refresh')){refreshes++;return new Response(JSON.stringify({token:'access-rotado',refreshToken:'refresh-rotado'}),{status:200});}
      if(opciones.headers.Authorization==='Bearer access-rotado')return new Response('{}',{status:200});
      respuestas++;
      if(respuestas===1)return new Promise(r=>{tardio=()=>r(new Response('{}',{status:401}));});
      return new Response('{}',{status:401});
    };
    const primera=request('/usuarios/me');await request('/usuarios/me');tardio();await primera;
    assert.equal(refreshes,1);assert.equal(e.datos.get('logired_session_id'),'contexto-A');
  } finally {e.restaurar();}
});

test('otro 401 despues del reintento no crea bucle de refresh',async()=>{
  const e=entorno();
  try {
    let llamadas=0,renovaciones=0;
    globalThis.fetch=async url=>{
      llamadas++;
      if(url.endsWith('/auth/refresh')){renovaciones++;return new Response(JSON.stringify({token:'rotado',refreshToken:'refresh-rotado'}),{status:200});}
      return new Response('{}',{status:401});
    };
    await assert.rejects(request('/usuarios/me'),err=>err.status===401);
    assert.equal(renovaciones,1);assert.equal(llamadas,3);
  } finally {e.restaurar();}
});

test('respuesta exitosa pendiente tambien se descarta si cambio la sesion',async()=>{
  const e=entorno();
  try {
    let responder;globalThis.fetch=async()=>new Promise(r=>{responder=()=>r(new Response('{}',{status:200}));});
    const pendiente=request('/usuarios/me');const rechazo=assert.rejects(pendiente,err=>err.code==='SESSION_CHANGED');
    guardarSesionLogin({id:202,token:'access-B',refreshToken:'refresh-B'});responder();await rechazo;
  } finally {e.restaurar();}
});

test('editar nombres o tema no reemplaza el contexto ni invalida solicitudes de la misma sesion',async()=>{
  const e=entorno();
  try {
    let responder;globalThis.fetch=async()=>new Promise(r=>{responder=()=>r(new Response('{}',{status:200}));});
    const pendiente=request('/usuarios/me');
    e.datos.set('logired_user',JSON.stringify({id:101,nombre:'Ficticio',tema:'CLARO'}));responder();
    assert.deepEqual(await pendiente,{});assert.equal(e.datos.get('logired_session_id'),'contexto-A');
  } finally {e.restaurar();}
});

test('lectura del marcador fallida no evita la limpieza de una sesion corrupta',()=>{
  const e=entorno();
  try {
    e.storage.getItem=()=>{throw new Error('Lectura no disponible');};
    assert.equal(cerrarSesionPorPassword(101,'contexto-A'),true);
    assert.deepEqual([...e.datos.keys()],['dato-ajeno']);
  } finally {e.restaurar();}
});
