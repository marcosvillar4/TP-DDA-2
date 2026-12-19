import { errorPasswordNueva } from './passwordPolicy.js';

/**
 * El enlace del correo lleva el token en el fragmento (#token=...): no viaja al servidor web,
 * no queda en sus logs ni en el header Referer.
 */
export function leerTokenDelHash(hash) {
  if (typeof hash !== 'string') return '';
  return new URLSearchParams(hash.replace(/^#/, '')).get('token')?.trim() || '';
}

export function errorEmailRecuperacion(email) {
  const valor = typeof email === 'string' ? email.trim() : '';
  if (!valor) return 'Ingresá tu correo electrónico.';
  return /^\S+@\S+\.\S+$/.test(valor) ? '' : 'Ingresá un correo válido.';
}

/** Misma política de contraseña que el resto de la app (passwordPolicy.js). */
export function errorRestablecerPassword({ passwordNuevo, confirmacionPassword }) {
  const errorNueva = errorPasswordNueva(passwordNuevo);
  if (errorNueva) return errorNueva;
  if (confirmacionPassword !== passwordNuevo) return 'La confirmación no coincide.';
  return '';
}