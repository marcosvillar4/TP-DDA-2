import { useEffect, useRef, useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { Bell, CalendarDays, LockKeyhole, Palette, ShieldCheck, Sun, Moon, UserRound } from "lucide-react";
import Swal from "sweetalert2";
import { useAuthUser } from "../../hooks/useAuthUser";
import { actualizarMiPerfil, actualizarMiTema, getMiUsuario } from "../../api/usuariosApi";
import { aplicarTema, guardarTemaEnSesion, TEMAS } from "../theme/tema";
import { cambiosPerfil, datosEditables, guardarPerfil, mensajeErrorPerfil, sincronizarPerfilEnSesion, validarPerfil } from "./perfil";
import "./styles/ConfiguracionPage.css";
import CambiarPasswordForm from "./CambiarPasswordForm";

const OPCIONES_TEMA = [
  {
    valor: TEMAS.CLARO,
    titulo: "Claro",
    descripcion: "Fondo blanco, ideal para ambientes iluminados.",
    Icono: Sun,
  },
  {
    valor: TEMAS.OSCURO,
    titulo: "Oscuro",
    descripcion: "Fondo oscuro, más cómodo con poca luz.",
    Icono: Moon,
  },
];

const SECCIONES = [
  { id: "mi-perfil", titulo: "Mi perfil", descripcion: "Tus datos personales", Icono: UserRound },
  { id: "seguridad", titulo: "Seguridad", descripcion: "Información de tu cuenta", Icono: ShieldCheck },
  { id: "notificaciones", titulo: "Notificaciones", descripcion: "Acceso a tus alertas", Icono: Bell },
  { id: "apariencia", titulo: "Apariencia", descripcion: "Claro u oscuro", Icono: Palette },
];

function formatearFecha(iso) {
  if (!iso) return null;
  const fecha = new Date(iso);
  if (Number.isNaN(fecha.getTime())) return null;
  return fecha.toLocaleDateString("es-AR", { day: "2-digit", month: "long", year: "numeric" });
}

export default function ConfiguracionPage() {
  const user = useAuthUser();
  const navigate = useNavigate();
  const [guardandoPassword, setGuardandoPassword] = useState(false);
  const [seccionActiva, setSeccionActiva] = useState("mi-perfil");
  const [navegacionCompacta, setNavegacionCompacta] = useState(() => window.matchMedia("(max-width: 760px)").matches);
  const botonesSecciones = useRef([]);
  const [tema, setTema] = useState(user?.tema ?? TEMAS.CLARO);
  const [guardando, setGuardando] = useState(false);
  const [cuenta, setCuenta] = useState(null);
  const [borrador, setBorrador] = useState(datosEditables(null));
  const [cargando, setCargando] = useState(true);
  const [recarga, setRecarga] = useState(0);
  const [editando, setEditando] = useState(false);
  const [guardandoPerfil, setGuardandoPerfil] = useState(false);
  const [errores, setErrores] = useState({});
  const [errorCarga, setErrorCarga] = useState("");
  const [errorGuardado, setErrorGuardado] = useState("");
  const [mensaje, setMensaje] = useState("");
  const envioEnCurso = useRef(false);
  const montado = useRef(false);

  useEffect(() => {
    const media = window.matchMedia("(max-width: 760px)");
    function actualizarNavegacion(event) { setNavegacionCompacta(event.matches); }
    media.addEventListener("change", actualizarNavegacion);
    return () => media.removeEventListener("change", actualizarNavegacion);
  }, []);

  function navegarSecciones(event, indice) {
    const siguiente = navegacionCompacta ? "ArrowRight" : "ArrowDown";
    const anterior = navegacionCompacta ? "ArrowLeft" : "ArrowUp";
    let destino;
    if (event.key === siguiente) destino = (indice + 1) % SECCIONES.length;
    else if (event.key === anterior) destino = (indice - 1 + SECCIONES.length) % SECCIONES.length;
    else if (event.key === "Home") destino = 0;
    else if (event.key === "End") destino = SECCIONES.length - 1;
    else return;
    event.preventDefault();
    setSeccionActiva(SECCIONES[destino].id);
    botonesSecciones.current[destino]?.focus();
  }

  useEffect(() => {
    let activo = true;
    montado.current = true;
    getMiUsuario()
      .then((datos) => {
        if (!activo) return;
        setCuenta(datos);
        setBorrador(datosEditables(datos));
        sincronizarPerfilEnSesion(datos);
        const temaActual = datos.tema ?? TEMAS.CLARO;
        setTema(temaActual);
        aplicarTema(temaActual);
        guardarTemaEnSesion(temaActual);
      })
      .catch((error) => { if (activo) setErrorCarga(mensajeErrorPerfil(error)); })
      .finally(() => { if (activo) setCargando(false); });
    return () => {
      activo = false;
      montado.current = false;
    };
  }, [recarga]);

  function recargarPerfil() {
    if (envioEnCurso.current) return;
    setCargando(true);
    setErrorCarga("");
    setErrorGuardado("");
    setMensaje("");
    setEditando(false);
    setErrores({});
    setRecarga((valor) => valor + 1);
  }

  function cancelarEdicion() {
    if (envioEnCurso.current) return;
    setBorrador(datosEditables(cuenta));
    setEditando(false);
    setErrores({});
    setErrorGuardado("");
    setMensaje("");
  }

  async function guardarMiPerfil(event) {
    event.preventDefault();
    if (!editando || envioEnCurso.current || guardando || guardandoPassword || cargando) return;
    if (String(cuenta?.id) !== String(user?.id)) {
      setErrorGuardado("La sesión cambió. Recargá el perfil antes de guardar.");
      return;
    }
    const cambios = cambiosPerfil(borrador, cuenta);
    const invalidos = validarPerfil(cambios);
    setErrores(invalidos);
    setMensaje("");
    setErrorGuardado("");
    if (Object.keys(invalidos).length || !Object.keys(cambios).length) return;
    envioEnCurso.current = true;
    setGuardandoPerfil(true);
    try {
      const resultado = await guardarPerfil(cambios, actualizarMiPerfil);
      if (!montado.current) return;
      setCuenta(resultado.usuario);
      setBorrador(datosEditables(resultado.usuario));
      setEditando(false);
      setMensaje(resultado.sesionActualizada
        ? "Tus datos se guardaron correctamente."
        : "Tus datos se guardaron, pero no se pudo actualizar la sesión local. Volvé a iniciar sesión para sincronizarla.");
    } catch (error) {
      if (montado.current) setErrorGuardado(mensajeErrorPerfil(error));
    } finally {
      envioEnCurso.current = false;
      if (montado.current) setGuardandoPerfil(false);
    }
  }

  async function elegirTema(nuevoTema) {
    if (nuevoTema === tema || guardando || guardandoPassword || envioEnCurso.current || cargando) return;

    const anterior = tema;
    setTema(nuevoTema);
    aplicarTema(nuevoTema);
    setGuardando(true);

    try {
      const actualizado = await actualizarMiTema(nuevoTema);
      guardarTemaEnSesion(actualizado.tema);
    } catch (err) {
      setTema(anterior);
      aplicarTema(anterior);
      Swal.fire({
        icon: "error",
        title: "No se pudo guardar el tema",
        text: err.message,
        confirmButtonColor: "#16223f",
      });
    } finally {
      setGuardando(false);
    }
  }

  const hayCambios = Object.keys(cambiosPerfil(borrador, cuenta)).length > 0;
  const fechaRegistro = formatearFecha(cuenta?.fechaCreacion);

  return (
    <div className="config-page">
      <header className="config-header">
        <h1 className="config-title">Configuración</h1>
        <p className="config-card-text">Gestioná tu cuenta y personalizá tu experiencia en LogiRed.</p>
      </header>

      <div className="config-layout">
        <nav className="config-navigation" aria-label="Configuración de la cuenta">
          <div className="config-nav" role="tablist" aria-label="Secciones de configuración"
            aria-orientation={navegacionCompacta ? "horizontal" : "vertical"}>
            {SECCIONES.map(({ id, titulo, descripcion, Icono }, indice) => (
              <button key={id} ref={(elemento) => { botonesSecciones.current[indice] = elemento; }}
                type="button" role="tab" id={`tab-${id}`} aria-controls={id}
                aria-selected={seccionActiva === id} tabIndex={seccionActiva === id ? 0 : -1}
                className={`config-nav-item ${seccionActiva === id ? "config-nav-item-active" : ""}`}
                onClick={() => setSeccionActiva(id)} onKeyDown={(event) => navegarSecciones(event, indice)}>
                <Icono size={20} aria-hidden="true" />
                <span className="config-nav-label"><span>{titulo}</span><small>{descripcion}</small></span>
              </button>
            ))}
          </div>
        </nav>

        <div className="config-content">
          <section className="config-card config-panel" id="mi-perfil" role="tabpanel" tabIndex={0}
            hidden={seccionActiva !== "mi-perfil"} aria-labelledby="tab-mi-perfil" aria-busy={cargando || guardandoPerfil}>
            <div className="config-section-heading">
              <div><h2 className="config-card-title">Mi perfil</h2>
                <p className="config-card-text">Consultá y actualizá tus datos personales.</p></div>
              {!cargando && !errorCarga && cuenta && <span className={`config-edit-state ${editando ? "config-edit-state-active" : ""}`}>
                {editando ? "Edición en curso" : "Solo lectura"}
              </span>}
            </div>
            {cargando ? <p className="config-loading" role="status">Cargando tu perfil...</p> : errorCarga ? (
              <div className="config-error" role="alert">
                <p>{errorCarga}</p>
                <button type="button" className="config-button" onClick={recargarPerfil}>Reintentar</button>
              </div>
            ) : cuenta && (
              <form onSubmit={guardarMiPerfil} noValidate>
                <fieldset className="config-fieldset">
                  <legend>Datos personales</legend>
                  <p className="config-fieldset-help">Podés editar tu nombre, apellido y teléfono.</p>
                <div className="config-form-grid">
                  {[{ campo: "nombre", titulo: "Nombre" }, { campo: "apellido", titulo: "Apellido" }, { campo: "telefono", titulo: "Teléfono" }].map(({ campo, titulo }) => (
                    <div className="config-field" key={campo}>
                      <label htmlFor={`perfil-${campo}`}>{titulo}</label>
                      <input id={`perfil-${campo}`} name={campo} type={campo === "telefono" ? "tel" : "text"}
                        autoComplete={campo === "nombre" ? "given-name" : campo === "apellido" ? "family-name" : "tel"}
                        value={borrador[campo]} readOnly={!editando} disabled={guardandoPerfil}
                        maxLength={campo === "telefono" ? 30 : 100} required
                        aria-invalid={Boolean(errores[campo])} aria-describedby={errores[campo] ? `error-${campo}` : undefined}
                        onChange={(event) => {
                          setBorrador((actual) => ({ ...actual, [campo]: event.target.value }));
                          setErrores((actual) => ({ ...actual, [campo]: undefined }));
                          setErrorGuardado(""); setMensaje("");
                        }} />
                      {errores[campo] && <span id={`error-${campo}`} className="config-field-error">{errores[campo]}</span>}
                    </div>
                  ))}
                </div>
                </fieldset>
                <fieldset className="config-fieldset config-account-fields">
                  <legend><LockKeyhole size={14} aria-hidden="true" /> Información de cuenta</legend>
                  <p className="config-fieldset-help">Estos datos son de solo lectura y no se modifican desde Mi perfil.</p>
                  <div className="config-form-grid">
                  {[{ campo: "email", titulo: "Email" }, { campo: "dni", titulo: "DNI" }, { campo: "rol", titulo: "Rol" }, { campo: "estado", titulo: "Estado" }].map(({ campo, titulo }) => (
                    <div className="config-field" key={campo}>
                      <label htmlFor={`perfil-${campo}`}>{titulo}</label>
                      <input id={`perfil-${campo}`} value={cuenta[campo] ?? "—"} readOnly />
                    </div>
                  ))}
                  </div>
                </fieldset>
                <p className="config-member"><CalendarDays size={16} aria-hidden="true" />
                  {fechaRegistro ? `Miembro desde: ${fechaRegistro}` : "Fecha de registro no disponible"}
                </p>
                {errorGuardado && <div className="config-error" role="alert"><p>{errorGuardado}</p><button type="button" className="config-button" onClick={recargarPerfil}>Recargar perfil</button></div>}
                {mensaje && <p className="config-success" role="status">{mensaje}</p>}
                <div className="config-form-footer">
                  <p className="config-card-text">{editando ? "Los cambios se aplican al guardar." : "Tus datos personales se guardan en tu cuenta."}</p>
                  <div className="config-actions">
                  {editando ? <>
                    <button className="config-button config-button-primary" type="submit" disabled={guardandoPerfil || guardando || guardandoPassword || !hayCambios}>{guardandoPerfil ? "Guardando..." : "Guardar cambios"}</button>
                    <button className="config-button" type="button" onClick={cancelarEdicion} disabled={guardandoPerfil}>Cancelar</button>
                  </> : <button className="config-button config-button-primary" type="button" disabled={guardando || guardandoPassword} onClick={() => { setEditando(true); setMensaje(""); }}>Editar perfil</button>}
                  </div>
                </div>
              </form>
            )}
          </section>

          <section className="config-card config-panel" id="seguridad" role="tabpanel" tabIndex={0}
            hidden={seccionActiva !== "seguridad"} aria-labelledby="tab-seguridad">
            <h2 className="config-card-title">Seguridad</h2>
            <p className="config-card-text">Información de acceso y protección de tu cuenta.</p>
            {cargando ? <p role="status">Cargando información de tu cuenta...</p> : errorCarga ? (
              <div className="config-error" role="alert"><p>{errorCarga}</p>
                <button type="button" className="config-button" onClick={recargarPerfil}>Reintentar</button></div>
            ) : cuenta && <dl className="config-datos">
              <div><dt>Email de acceso</dt><dd>{cuenta.email ?? "—"}</dd></div>
              <div><dt>Rol</dt><dd>{cuenta.rol ?? "—"}</dd></div>
              <div><dt>Estado de la cuenta</dt><dd>{cuenta.estado ?? "—"}</dd></div>
            </dl>}
            {seccionActiva === "seguridad" && cuenta && !errorCarga && !cargando && (
              <CambiarPasswordForm usuarioId={cuenta.id} disabled={guardando || guardandoPerfil || guardandoPassword}
                onGuardando={setGuardandoPassword} onConfirmado={(sesionCerrada) => {
                  aplicarTema(TEMAS.CLARO);
                  navigate("/", { replace: true });
                  Swal.fire({ icon: sesionCerrada ? "success" : "warning", title: "Contraseña actualizada",
                    text: sesionCerrada ? "Iniciá sesión nuevamente con tu nueva contraseña."
                      : "El servidor confirmó el cambio, pero no se pudo limpiar esta sesión local. Cerrá la sesión del navegador antes de continuar.",
                    confirmButtonColor: "#16223f" });
                }} />
            )}
          </section>

          <section className="config-card config-panel" id="notificaciones" role="tabpanel" tabIndex={0}
            hidden={seccionActiva !== "notificaciones"} aria-labelledby="tab-notificaciones">
            <h2 className="config-card-title">Notificaciones</h2>
            <p className="config-card-text">Consultá las alertas que recibís en LogiRed.</p>
            <div className="config-info-block">
              <Bell size={20} aria-hidden="true" />
              <div><h3>Central de alertas</h3>
                <p>Las preferencias de envío todavía no se pueden configurar desde esta pantalla.</p>
                <Link className="config-link" to="/alertas">Ver mis alertas <span aria-hidden="true">→</span></Link></div>
            </div>
          </section>

          <section className="config-card config-panel" id="apariencia" role="tabpanel" tabIndex={0}
            hidden={seccionActiva !== "apariencia"} aria-labelledby="tab-apariencia">
            <h2 className="config-card-title">Apariencia</h2>
            <p className="config-card-text">
              Elegí cómo querés ver LogiRed. Se guarda en tu cuenta y se aplica en todos tus dispositivos.
            </p>

            <div className="config-temas" role="radiogroup" aria-label="Tema de la interfaz">
              {OPCIONES_TEMA.map(({ valor, titulo, descripcion, Icono }) => (
                <label
                  key={valor}
                  className={`config-tema ${tema === valor ? "config-tema-activo" : ""} ${guardando || guardandoPerfil || guardandoPassword || cargando ? "config-tema-disabled" : ""}`}
                >
                  <input type="radio" name="tema-interfaz" value={valor} checked={tema === valor}
                    onChange={() => elegirTema(valor)} disabled={guardando || guardandoPerfil || guardandoPassword || cargando}
                    aria-labelledby={`tema-${valor}-titulo`} aria-describedby={`tema-${valor}-descripcion`} />
                  <Icono size={22} aria-hidden="true" />
                  <span className="config-tema-titulo" id={`tema-${valor}-titulo`}>{titulo}</span>
                  <span className="config-tema-desc" id={`tema-${valor}-descripcion`}>{descripcion}</span>
                </label>
              ))}
            </div>
            {guardando && <p className="config-theme-status" role="status">Guardando apariencia...</p>}
          </section>
        </div>
      </div>
    </div>
  );
}
