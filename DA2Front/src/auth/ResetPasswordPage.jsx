import { useEffect, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import Swal from "sweetalert2";
import { restablecerPasswordRequest } from "../../api/authApi";
import { AuthLayout } from "./AuthLayout";
import { AuthCard } from "./AuthCard";
import { Logo } from "./components/Logo";
import { PasswordField } from "./components/PasswordField";
import { Button } from "./components/Button";
import { errorRestablecerPassword, leerTokenDelHash } from "./recuperarPassword";
import "./styles/LoginForm.css";
import "./styles/RecuperarPassword.css";

export default function ResetPasswordPage() {
  const navigate = useNavigate();
  // Se lee una sola vez y después se borra de la URL (historial, capturas, "compartir pantalla").
  const [token] = useState(() => leerTokenDelHash(window.location.hash));
  const [passwordNuevo, setPasswordNuevo] = useState("");
  const [confirmacionPassword, setConfirmacionPassword] = useState("");
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (window.location.hash) {
      window.history.replaceState(null, "", window.location.pathname);
    }
  }, []);

  async function handleSubmit(e) {
    e.preventDefault();
    const error = errorRestablecerPassword({ passwordNuevo, confirmacionPassword });
    if (error) {
      Swal.fire({ icon: "warning", title: "Revisá la contraseña", text: error, confirmButtonColor: "#16223f" });
      return;
    }
    setLoading(true);
    try {
      await restablecerPasswordRequest({ token, passwordNuevo, confirmacionPassword });
      setPasswordNuevo("");
      setConfirmacionPassword("");
      await Swal.fire({
        icon: "success",
        title: "Contraseña actualizada",
        text: "Ya podés iniciar sesión con tu nueva contraseña.",
        confirmButtonColor: "#16223f",
      });
      navigate("/");
    } catch (err) {
      Swal.fire({ icon: "error", title: "No se pudo cambiar la contraseña", text: err.message, confirmButtonColor: "#16223f" });
    } finally {
      setLoading(false);
    }
  }

  return (
    <AuthLayout>
      <AuthCard>
        <div className="login-form">
          <Logo />
          {token ? (
            <form onSubmit={handleSubmit} className="login-form" noValidate>
              <h1 className="recovery-title">Elegí una nueva contraseña</h1>
              <p className="recovery-text">
                Al guardarla se cerrarán todas tus sesiones abiertas.
              </p>
              <div className="login-form-fields">
                <PasswordField
                  id="passwordNuevo"
                  label="Nueva contraseña"
                  placeholder="••••••••"
                  value={passwordNuevo}
                  onChange={(e) => setPasswordNuevo(e.target.value)}
                  autoComplete="new-password"
                />
                <PasswordField
                  id="confirmacionPassword"
                  label="Confirmar nueva contraseña"
                  placeholder="••••••••"
                  value={confirmacionPassword}
                  onChange={(e) => setConfirmacionPassword(e.target.value)}
                  autoComplete="new-password"
                />
              </div>
              <Button type="submit" loading={loading} loadingText="Guardando...">
                Cambiar contraseña
              </Button>
            </form>
          ) : (
            <>
              <h1 className="recovery-title">Enlace no válido</h1>
              <p className="recovery-text">
                Este enlace está incompleto o ya no sirve. Pedí uno nuevo para continuar.
              </p>
              <div className="recovery-footer">
                <Link to="/forgot-password" className="recovery-footer-link">Solicitar un enlace nuevo</Link>
              </div>
            </>
          )}
          <div className="recovery-footer">
            <Link to="/" className="recovery-footer-link">Volver a iniciar sesión</Link>
          </div>
        </div>
      </AuthCard>
    </AuthLayout>
  );
}