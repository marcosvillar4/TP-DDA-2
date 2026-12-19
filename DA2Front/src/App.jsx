import { Routes, Route } from "react-router-dom";
import LoginPage from "./auth/LoginPage";
import RegisterForm from "./auth/RegisterForm";
import DashboardLayout from "./layout/DashboardLayout";
import { EnTrabajoPage } from "./layout/components/EnTrabajoPage";
import { NAV_ITEMS } from "./layout/navConfig";
import ComercioDetail from "./comercios/ComercioDetail";
import ComercioForm from "./comercios/ComercioForm";
import PedidoDetail from "./pedidos/PedidoDetail";
import PedidoForm from "./pedidos/PedidoForm";
import SeguimientoPage from "./seguimiento/SeguimientoPage";
import RepartidorDetail from "./repartidores/RepartidorDetail";
import UsuarioDetailPage from "./usuarios/UsuarioDetailPage";
import DepositoDetail from "./depositos/DepositoDetail";
import ForgotPasswordPage from "./auth/ForgotPasswordPage";
import ResetPasswordPage from "./auth/ResetPasswordPage";
import RoleGuard from "./layout/RoleGuard";
import { PERMISOS_RUTA } from "./layout/routePermissions";

/**
 * Rutas "hijas" que no son ítems de sidebar (detalle, alta, edición),
 * pero sí necesitan su propia ruta dentro del mismo layout fijo.
 * Se resuelven aparte de NAV_ITEMS porque no deben aparecer en el menú.
 * Mismo criterio que NAV_ITEMS: agregar acá, no tocar el resto.
 */
const EXTRA_ROUTES = [
  { path: "/comercios/:id/editar", element: ComercioForm },
  { path: "/comercios/:id", element: ComercioDetail },
  { path: "/pedidos/nuevo", element: PedidoForm },
  { path: "/pedidos/:id", element: PedidoDetail },
  { path: "/repartidores/:id", element: RepartidorDetail },
  { path: "/depositos/:id", element: DepositoDetail },
  { path: "/seguimiento/:id", element: SeguimientoPage },
  { path: "/usuarios/:id", element: UsuarioDetailPage},
];

function App() {
  return (
    <Routes>
      {/* Rutas públicas */}
      <Route path="/" element={<LoginPage />} />
      <Route path="/register" element={<RegisterForm />} />
      <Route path="/forgot-password" element={<ForgotPasswordPage />} />
      <Route path="/reset-password" element={<ResetPasswordPage />} />

      <Route element={<DashboardLayout />}>
        {NAV_ITEMS.map((item) => (
          <Route
            key={item.key}
            path={item.path}
            element={
              <RoleGuard roles={item.roles}>
                {item.element ? <item.element /> : <EnTrabajoPage titulo={item.label} />}
              </RoleGuard>
            }
          />
        ))}

        {EXTRA_ROUTES.map((route) => (
          <Route key={route.path} path={route.path} element={
            <RoleGuard roles={PERMISOS_RUTA[route.path]}><route.element /></RoleGuard>
          } />
        ))}
      </Route>


    </Routes>
  );
}

export default App;
