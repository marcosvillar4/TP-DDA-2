import { useEffect, useRef, useState } from "react";
import Swal from "sweetalert2";
import { PasswordField } from "../auth/components/PasswordField";
import { actualizarMiPassword } from "../../api/usuariosApi";
import { cambiarPassword, cerrarSesionPorPassword, passwordVacia, validarCambioPassword } from "./password";
import { capturarSesion, exigirSesion } from "../../api/session";
import { confirmarCambioPassword } from "./confirmacionPassword";

export default function CambiarPasswordForm({ usuarioId, disabled, onGuardando, onConfirmado }) {
  const [datos, setDatos] = useState(passwordVacia);
  const [errores, setErrores] = useState({});
  const [error, setError] = useState("");
  const [fase, setFase] = useState("reposo");
  const ocupado = fase !== "reposo";
  const guardando = fase === "procesando";
  const enviando = useRef(false);
  const montado = useRef(false);

  useEffect(() => {
    montado.current = true;
    return () => { montado.current = false; };
  }, []);

  function limpiar() { if (montado.current) setDatos(passwordVacia()); }
  function cancelar() {
    if (enviando.current) return;
    limpiar(); setErrores({}); setError("");
  }

  async function guardar(event) {
    event.preventDefault();
    if (disabled || enviando.current) return;
    const invalidos = validarCambioPassword(datos);
    setErrores(invalidos); setError("");
    if (Object.keys(invalidos).length) return;
    try {
      const sesion = capturarSesion();
      if (sesion.usuarioId !== String(usuarioId)) throw new Error("La sesión cambió. Volvé a abrir Configuración.");
      const confirmacion = await confirmarCambioPassword({
        datos, dialogo: Swal, control: enviando,
        onEstado: (estado) => {
          if (montado.current) setFase(estado);
          onGuardando(estado !== "reposo");
        },
        ejecutar: () => {
          // El usuario pudo cerrar sesión o abandonar el formulario mientras decidía.
          exigirSesion(sesion);
          if (!montado.current) throw new Error("Volvé a abrir Seguridad para cambiar la contraseña.");
          return cambiarPassword(datos, actualizarMiPassword, limpiar,
            () => cerrarSesionPorPassword(usuarioId, sesion.contexto));
        },
      });
      if (!confirmacion.confirmado) return;
      // Aunque se cambie de panel durante el request, el cambio confirmado debe cerrar sesion.
      onConfirmado(confirmacion.resultado.sesionCerrada);
    } catch (fallo) {
      limpiar();
      if (montado.current) setError(fallo.message || "No se pudo confirmar el cambio. Volvé a ingresar los datos.");
    }
  }

  return (
    <form className="config-password-form" onSubmit={guardar} noValidate aria-busy={ocupado}>
      <h3>Cambiar contraseña</h3>
      <p className="config-card-text">Al confirmar, se revocan tus refresh tokens y se cierra esta sesión.
        Los accesos ya emitidos pueden seguir vigentes hasta 15 minutos.</p>
      <div className="config-password-fields">
        {[
          { campo: "passwordActual", titulo: "Contraseña actual", autoComplete: "current-password" },
          { campo: "passwordNuevo", titulo: "Nueva contraseña", autoComplete: "new-password" },
          { campo: "confirmacionPassword", titulo: "Confirmar nueva contraseña", autoComplete: "new-password" },
        ].map(({ campo, titulo, autoComplete }) => (
          <div key={campo} className="config-field">
            <PasswordField label={titulo} id={`seguridad-${campo}`} name={campo} autoComplete={autoComplete}
              value={datos[campo]} disabled={disabled || ocupado}
              aria-invalid={Boolean(errores[campo])} aria-describedby={errores[campo] ? `error-${campo}` : undefined}
              onChange={(event) => {
                setDatos((actual) => ({ ...actual, [campo]: event.target.value }));
                setErrores((actual) => ({ ...actual, [campo]: undefined })); setError("");
              }} />
            {errores[campo] && <span className="config-field-error" id={`error-${campo}`}>{errores[campo]}</span>}
          </div>
        ))}
      </div>
      {error && <p className="config-error" role="alert">{error}</p>}
      {guardando && <p className="config-card-text" role="status">Actualizando contraseña… Esperá a que termine la operación.</p>}
      <div className="config-form-footer">
        <p className="config-card-text">Mínimo 8 caracteres; máximo 72 bytes UTF-8. No se recortan espacios.</p>
        <div className="config-actions">
          <button type="submit" className="config-button config-button-primary" disabled={disabled || ocupado}>
            {guardando ? "Guardando..." : ocupado ? "Esperando confirmación..." : "Cambiar contraseña"}</button>
          <button type="button" className="config-button" onClick={cancelar} disabled={ocupado}>Cancelar</button>
        </div>
      </div>
    </form>
  );
}
