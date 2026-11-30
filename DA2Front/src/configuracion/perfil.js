export const CAMPOS_PERFIL = ['nombre', 'apellido', 'telefono'];
const NOMBRE = /^[\p{L}\p{M}][\p{L}\p{M} '’.-]*$/u;
const TELEFONO = /^(?=(?:\D*\d){7,15}\D*$)\+?[0-9][0-9 ()-]*$/;

export function datosEditables(usuario) {
  return Object.fromEntries(CAMPOS_PERFIL.map((campo) => [campo, usuario?.[campo] ?? '']));
}

export function cambiosPerfil(borrador, original) {
  return Object.fromEntries(CAMPOS_PERFIL
    .filter((campo) => borrador[campo].trim() !== (original?.[campo] ?? '').trim())
    .map((campo) => [campo, borrador[campo].trim()]));
}

export function validarPerfil(cambios) {
  const errores = {};
  for (const campo of Object.keys(cambios)) {
    const valor = cambios[campo];
    if (!CAMPOS_PERFIL.includes(campo)) {
      errores[campo] = 'Este campo no se puede editar.';
    } else if (typeof valor !== 'string' || !valor.trim()) {
      errores[campo] = 'Este dato es obligatorio.';
    } else if (campo === 'telefono') {
      if (valor.length > 30 || !TELEFONO.test(valor)) {
        errores[campo] = 'Usá de 7 a 15 dígitos; se admite + inicial, espacios, paréntesis y guiones.';
      }
    } else if (valor.length > 100 || !NOMBRE.test(valor)) {
      errores[campo] = 'Usá hasta 100 caracteres: letras, espacios, puntos, apóstrofes o guiones.';
    }
  }
  return errores;
}

/** No guardar mas datos personales en localStorage ni sustituir tokens o tema. */
export function sincronizarPerfilEnSesion(usuario) {
  try {
    const actual = JSON.parse(localStorage.getItem('logired_user'));
    if (!actual || String(actual.id) !== String(usuario.id)) return false;
    localStorage.setItem('logired_user', JSON.stringify({ ...actual, nombre: usuario.nombre, apellido: usuario.apellido }));
    window.dispatchEvent(new Event('logired:usuario-actualizado'));
    return true;
  } catch {
    return false;
  }
}

/** Separa el guardado confirmado de errores locales al actualizar la sesion. */
export async function guardarPerfil(cambios, actualizar, sincronizar = sincronizarPerfilEnSesion) {
  const errores = validarPerfil(cambios);
  if (!Object.keys(cambios).length || Object.keys(errores).length) {
    const error = new Error('Revisá los datos del perfil antes de guardar.');
    error.campos = errores;
    throw error;
  }
  const usuario = await actualizar(cambios);
  const camposInvalidos = CAMPOS_PERFIL.some((campo) => {
    const valor = usuario?.[campo];
    // NULL solo es admisible en campos historicos no editados; los cambios deben confirmarse.
    return Object.hasOwn(cambios, campo)
      ? typeof valor !== 'string' || valor !== cambios[campo].trim()
      : valor !== null && typeof valor !== 'string';
  });
  if (usuario?.id == null || camposInvalidos) {
    throw new Error('El servidor no confirmó los datos actualizados. Recargá el perfil antes de reintentar.');
  }
  return { usuario, sesionActualizada: sincronizar(usuario) };
}

export function mensajeErrorPerfil(error) {
  const mensajes = {
    400: 'Revisá los datos enviados.',
    401: 'Tu sesión venció o no es válida. Iniciá sesión nuevamente.',
    403: 'No tenés permiso para realizar esta operación.',
    404: 'No se encontró tu perfil. Recargá la página o iniciá sesión nuevamente.',
    409: 'El perfil no pudo actualizarse por un conflicto. Recargalo antes de reintentar.',
  };
  if ([401, 403, 404].includes(error?.status)) return mensajes[error.status];
  return error?.message || mensajes[error?.status] || 'No se pudo completar la operación. Intentá nuevamente.';
}
