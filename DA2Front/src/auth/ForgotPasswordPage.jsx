import { useState } from "react";
import { Link } from "react-router-dom";
import Swal from "sweetalert2";
import { olvidePasswordRequest } from "../../api/authApi";
import { AuthLayout } from "./AuthLayout";
import { AuthCard } from "./AuthCard";
import { Logo } from "./components/Logo";
import { TextField } from "./components/TextField";
import { Button } from "./components/Button";
import { errorEmailRecuperacion } from "./recuperarPassword";
import "./styles/LoginForm.css";
import "./styles/RecuperarPassword.css";

export default function ForgotPasswordPage() {
  const [email, setEmail] = useState("");
  const [loading, setLoading] = useState(false);
  const [enviado, setEnviado] = useState(false);

  async function handleSubmit(e) {
    e.preventDefault();
    const error = errorEmailRecuperacion(email);
    if (error) {
      Swal.fire({ icon: "warning", title: "Revisá el correo", text: error, confirmButtonColor: "#16223f" });
      return;
    }
    setLoading(true);
    try {
      await olvidePasswordRequest(email.trim());
      setEnviado(true);
    } catch (err) {
      Swal.fire({ icon: "error", title: "No se pudo enviar", text: err.message, confirmButtonColor: "#16223f" });
    } finally {
      setLoading(false);
    }
  }

  return (
    <AuthLayout>
      <AuthCard>
        <div className="login-form">
          <Logo />
          {enviado ? (
            <>
              <h1 className="recovery-title">Revisá tu correo</h1>
              <p className="recovery-text">
                Si <strong>{email.trim()}</strong> está registrado, te enviamos un enlace para
                restablecer tu contraseña. Puede tardar unos minutos y vence pronto; si no lo ves,
                mirá la carpeta de spam.
              </p>
            </>
          ) : (
            <form onSubmit={handleSubmit} className="login-form" noValidate>
              <h1 className="recovery-title">¿Olvidaste tu contraseña?</h1>
              <p className="recovery-text">
                Ingresá tu correo y te enviaremos un enlace para elegir una nueva.
              </p>
              <TextField
                id="email"
                label="Correo electrónico"
                type="email"
                placeholder="admin@logired.com.ar"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                autoComplete="username"
              />
              <Button type="submit" loading={loading} loadingText="Enviando...">
                Enviar enlace
              </Button>
            </form>
          )}
          <div className="recovery-footer">
            <Link to="/" className="recovery-footer-link">Volver a iniciar sesión</Link>
          </div>
        </div>
      </AuthCard>
    </AuthLayout>
  );
}