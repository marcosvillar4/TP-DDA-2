import { refreshTokenRequest } from "./authApi.js";
import { capturarSesion, exigirSesion, limpiarSesionLocal } from "./session.js";

const API_BASE_URL = import.meta.env?.VITE_API_BASE_URL || "http://localhost:8081";
let renovacionPendiente = null;

async function renovarSesion(sesion, refreshToken) {
  exigirSesion(sesion);
  if (renovacionPendiente?.contexto === sesion.contexto && renovacionPendiente.token === refreshToken) {
    return renovacionPendiente.promesa;
  }
  const promesa = (async () => {
    const refreshed = await refreshTokenRequest(refreshToken);
    const actual = exigirSesion(sesion);
    if (actual.refresh !== refreshToken) throw new Error("La credencial de renovación cambió durante la solicitud.");
    if (!refreshed?.token || !refreshed?.refreshToken) throw new Error("El servidor no confirmó la renovación.");
    localStorage.setItem("logired_token", refreshed.token);
    localStorage.setItem("logired_refresh_token", refreshed.refreshToken);
  })();
  renovacionPendiente = { contexto: sesion.contexto, token: refreshToken, promesa };
  try { await promesa; }
  finally { if (renovacionPendiente?.promesa === promesa) renovacionPendiente = null; }
}

export async function request(path, options = {}) {
  return enviar(path, options, capturarSesion(), false);
}

async function enviar(path, options, sesion, reintentada) {
  const { expectedStatus, retryUnauthorized = true, ...fetchOptions } = options;
  const antes = exigirSesion(sesion);
  let response;
  try {
    response = await fetch(`${API_BASE_URL}${path}`, {
      ...fetchOptions,
      headers: {
        "Content-Type": "application/json",
        ...(antes.token ? { Authorization: `Bearer ${antes.token}` } : {}),
        ...(options.headers || {}),
      },
    });
  } catch {
    exigirSesion(sesion);
    throw new Error("No se pudo conectar con el servidor. Verificá que el backend esté corriendo en localhost:8081.");
  }

  const actual = exigirSesion(sesion);
  if (response.status === 401 && !reintentada && retryUnauthorized) {
    // Otro request de la misma sesion ya pudo renovar mientras llegaba este 401.
    if (actual.token && actual.token !== antes.token) return enviar(path, options, sesion, true);
    if (actual.refresh) {
      try {
        await renovarSesion(sesion, actual.refresh);
      } catch (error) {
        if (error.code === "SESSION_CHANGED") throw error;
        exigirSesion(sesion);
        limpiarSesionLocal({ usuarioId: sesion.usuarioId, contextoEsperado: sesion.contexto });
        throw Object.assign(new Error("La sesión venció. Iniciá sesión nuevamente."), { status: 401 });
      }
      exigirSesion(sesion);
      return enviar(path, options, sesion, true);
    }
  }

  if (!response.ok) {
    let message = "Ocurrió un error inesperado. Intentá nuevamente.";
    try {
      const body = await response.json();
      if (body?.message) message = body.message;
    } catch { /* No volcar cuerpos ni errores de parsing. */ }
    exigirSesion(sesion);
    throw Object.assign(new Error(message), { status: response.status });
  }
  if (expectedStatus !== undefined && response.status !== expectedStatus) {
    throw new Error("El servidor no confirmó la operación con la respuesta esperada.");
  }
  const text = await response.text();
  exigirSesion(sesion);
  return text ? JSON.parse(text) : null;
}
