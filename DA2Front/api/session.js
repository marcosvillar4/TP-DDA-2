const CLAVES = ['logired_session_id', 'logired_refresh_token', 'logired_token', 'logired_user'];

export function errorSesionCambiada() {
  return Object.assign(new Error('La sesión cambió. Volvé a realizar la operación desde la sesión actual.'),
    { status: 401, code: 'SESSION_CHANGED' });
}

function leerEstado() {
  try {
    const usuario = JSON.parse(localStorage.getItem('logired_user'));
    return {
      usuarioId: usuario?.id == null ? null : String(usuario.id),
      contexto: localStorage.getItem('logired_session_id'),
      token: localStorage.getItem('logired_token'),
      refresh: localStorage.getItem('logired_refresh_token'),
    };
  } catch { throw errorSesionCambiada(); }
}

/** El marcador no es una credencial. Cambia en cada login; se conserva al renovar JWT. */
export function capturarSesion() {
  let estado = leerEstado();
  if (estado.contexto?.startsWith('pendiente:')) throw errorSesionCambiada();
  if (estado.usuarioId && (estado.token || estado.refresh) && !estado.contexto) {
    // Compatibilidad con sesiones existentes anteriores al marcador.
    const contexto = crypto.randomUUID();
    localStorage.setItem('logired_session_id', contexto);
    const actual = leerEstado();
    if (actual.contexto !== contexto || actual.usuarioId !== estado.usuarioId
        || actual.token !== estado.token || actual.refresh !== estado.refresh) throw errorSesionCambiada();
    estado = actual;
  }
  return Object.freeze(estado);
}

export function exigirSesion(esperada) {
  const actual = leerEstado();
  if (actual.contexto !== esperada.contexto || actual.usuarioId !== esperada.usuarioId
      || actual.contexto?.startsWith('pendiente:')) throw errorSesionCambiada();
  return actual;
}

export function guardarSesionLogin(data) {
  const contexto = crypto.randomUUID();
  // Publicar el contexto definitivo al final: otras solicitudes no usan un login a medio escribir.
  localStorage.setItem('logired_session_id', `pendiente:${contexto}`);
  try {
    localStorage.setItem('logired_token', data.token);
    if (data.refreshToken) localStorage.setItem('logired_refresh_token', data.refreshToken);
    else localStorage.removeItem('logired_refresh_token');
    localStorage.setItem('logired_user', JSON.stringify({ id: data.id, nombre: data.nombre,
      apellido: data.apellido, email: data.email, rol: data.rol, tema: data.tema }));
    localStorage.setItem('logired_session_id', contexto);
    return contexto;
  } catch {
    limpiarSesionLocal();
    throw new Error('No se pudo guardar la sesión local. Iniciá sesión nuevamente.');
  }
}

/** Limpieza independiente de parsing y de errores por clave. Nunca borra storage ajeno. */
export function limpiarSesionLocal({ usuarioId, contextoEsperado } = {}) {
  if (contextoEsperado != null) {
    try {
      if (localStorage.getItem('logired_session_id') !== contextoEsperado) return false;
    } catch { /* Si no se puede leer el contexto, intentar igualmente borrar las credenciales. */ }
  }
  if (usuarioId != null) {
    try {
      const actual = JSON.parse(localStorage.getItem('logired_user'));
      if (actual?.id != null && String(actual.id) !== String(usuarioId)) return false;
    } catch { /* Un perfil ilegible no impide eliminar credenciales. */ }
  }
  let completo = true;
  for (const clave of CLAVES) {
    try { localStorage.removeItem(clave); } catch { completo = false; }
  }
  try { window.dispatchEvent(new Event('logired:usuario-actualizado')); }
  catch { /* La notificacion no condiciona el borrado de credenciales. */ }
  return completo;
}
