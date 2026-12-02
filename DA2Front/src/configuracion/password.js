import { errorPasswordNueva } from '../auth/passwordPolicy.js';
import { limpiarSesionLocal } from '../../api/session.js';

export function passwordVacia() {
  return { passwordActual: '', passwordNuevo: '', confirmacionPassword: '' };
}

export function validarCambioPassword(datos) {
  const errores = {};
  if (typeof datos.passwordActual !== 'string') errores.passwordActual = 'Ingresá tu contraseña actual.';
  const nueva = datos.passwordNuevo;
  const errorNueva = errorPasswordNueva(nueva);
  if (errorNueva) {
    errores.passwordNuevo = errorNueva;
  } else if (nueva === datos.passwordActual) {
    errores.passwordNuevo = 'La contraseña nueva debe ser diferente de la actual.';
  }
  if (datos.confirmacionPassword !== nueva) errores.confirmacionPassword = 'La confirmación no coincide.';
  return errores;
}

/** Sin persistencia de contraseñas. Solo despues de un 204 confirmado se limpia la sesion. */
export async function cambiarPassword(datos, actualizar, limpiarCampos, cerrarSesion) {
  const errores = validarCambioPassword(datos);
  if (Object.keys(errores).length) {
    const error = new Error('Revisá los datos antes de guardar.');
    error.campos = errores;
    throw error;
  }
  const { passwordActual, passwordNuevo, confirmacionPassword } = datos;
  const respuesta = await actualizar({ passwordActual, passwordNuevo, confirmacionPassword });
  if (respuesta !== null) throw new Error('El servidor no confirmó el cambio de contraseña.');
  limpiarCampos();
  return { sesionCerrada: cerrarSesion() };
}

export function cerrarSesionPorPassword(usuarioId, contextoEsperado) {
  return limpiarSesionLocal({ usuarioId, contextoEsperado });
}
