import { test, expect } from '@playwright/test';

const API_URL = process.env.API_URL || 'http://localhost:8081';
const PASSWORD = process.env.SEED_PASSWORD || 'admin123';

const ACCOUNTS = {
  admin: { email: 'admin@da2back.com', password: PASSWORD, rolLabel: 'Administrador' },
  comercio: { email: 'urbanshoes@da2back.com', password: PASSWORD, rolLabel: 'Comercio' },
  repartidor: { email: 'repartidor@da2back.com', password: PASSWORD, rolLabel: 'Repartidor' },
};

async function loginEnNavegador(page, email, password) {
  await page.goto('/');
  await expect(page.locator('#email')).toBeVisible();
  await page.fill('#email', email);
  await page.fill('#password', password);
  await page.getByRole('button', { name: 'Iniciar sesión' }).click();
}

test.describe('LogiRed - Escenarios críticos E2E (F4)', () => {
  test('E2E-01: Login inválido muestra error y login válido como COMERCIO abre el dashboard', async ({ page }) => {
    const pageErrors = [];
    page.on('pageerror', (err) => pageErrors.push(err.message));

    // Caso negativo: contraseña incorrecta (sin revelar existencia de usuario)
    await loginEnNavegador(page, 'no.existe.e2e@logired.test', 'clave-incorrecta');
    await expect(page.locator('.swal2-popup')).toBeVisible();
    await expect(page.locator('.swal2-title')).toContainText('No se pudo iniciar sesión');
    await page.locator('.swal2-confirm').click();
    await expect(page).toHaveURL(/\/$/);

    // Caso positivo: COMERCIO sembrado
    await loginEnNavegador(page, ACCOUNTS.comercio.email, ACCOUNTS.comercio.password);
    await expect(page).toHaveURL(/\/dashboard$/, { timeout: 15_000 });
    await expect(page.locator('.topbar-user-name')).toContainText('Urban Shoes');
    await expect(page.locator('.topbar-user-role')).toContainText('Comercio');

    expect(pageErrors, 'No debe haber errores JS sin capturar').toEqual([]);
  });

  test('E2E-02: Control de acceso por rol en rutas privadas (RoleGuard + URL directa)', async ({ page }) => {
    // 1) COMERCIO intenta entrar por URL directa a rutas de ADMIN y REPARTIDOR
    await loginEnNavegador(page, ACCOUNTS.comercio.email, ACCOUNTS.comercio.password);
    await expect(page).toHaveURL(/\/dashboard$/, { timeout: 15_000 });

    await page.goto('/usuarios');
    await expect(page).not.toHaveURL(/\/usuarios$/);

    await page.goto('/mis-pedidos');
    await expect(page).not.toHaveURL(/\/mis-pedidos$/);

    // Limpiar sesión para probar REPARTIDOR
    await page.locator('.topbar-logout').click();
    await expect(page).toHaveURL(/\/$/);

    // 2) REPARTIDOR accede a /dashboard y /mis-pedidos, pero NO a /pedidos/nuevo ni /usuarios
    await loginEnNavegador(page, ACCOUNTS.repartidor.email, ACCOUNTS.repartidor.password);
    await expect(page).toHaveURL(/\/dashboard$/, { timeout: 15_000 });
    await expect(page.locator('.topbar-user-role')).toContainText('Repartidor');

    await page.goto('/mis-pedidos');
    await expect(page).toHaveURL(/\/mis-pedidos$/);

    await page.goto('/pedidos/nuevo');
    await expect(page).toHaveURL(/\/dashboard$/);

    await page.goto('/usuarios');
    await expect(page).toHaveURL(/\/dashboard$/);
  });

  test('E2E-03: Flujo principal de negocio — crear pedido con cotización, ver detalle y cancelar', async ({ page }) => {
    const pageErrors = [];
    page.on('pageerror', (err) => pageErrors.push(err.message));

    await loginEnNavegador(page, ACCOUNTS.comercio.email, ACCOUNTS.comercio.password);
    await expect(page).toHaveURL(/\/dashboard$/, { timeout: 15_000 });

    // Navegar a Pedidos -> Nuevo pedido
    await page.goto('/pedidos');
    await expect(page.locator('.pedidos-list-title')).toContainText('Pedidos');
    await page.getByRole('button', { name: /Nuevo pedido/i }).click();
    await expect(page).toHaveURL(/\/pedidos\/nuevo$/);

    // Esperar inventario disponible del depósito y agregar 1 producto
    const btnAgregar = page.getByRole('button', { name: /Agregar/i }).first();
    await expect(btnAgregar).toBeVisible({ timeout: 15_000 });
    await btnAgregar.click();
    await expect(page.getByText('Cant: 1')).toBeVisible();

    // Ingresar dirección destino única para ubicar el pedido
    const destinoUnico = `Av. Rivadavia 2500 E2E-${Date.now()}, CABA`;
    await page.fill('input[name="direccionDestino"]', destinoUnico);

    // Crear pedido
    await page.getByRole('button', { name: /Crear Pedido/i }).click();
    await expect(page.locator('.swal2-popup')).toBeVisible({ timeout: 15_000 });
    await expect(page.locator('.swal2-title')).toContainText('¡Éxito!');
    await page.locator('.swal2-confirm').click();

    // Verificar en listado de pedidos y abrir su detalle
    await expect(page).toHaveURL(/\/pedidos$/);
    const filaPedido = page.locator('tbody tr', { hasText: destinoUnico });
    await expect(filaPedido).toBeVisible({ timeout: 15_000 });
    await filaPedido.getByRole('button', { name: /Ver/i }).click();

    await expect(page).toHaveURL(/\/pedidos\/\d+$/);
    await expect(page.locator('.pedido-detail-title')).toContainText(/LOG-\d+/);
    await expect(page.getByText(destinoUnico)).toBeVisible();

    // Cancelar el pedido para verificar la transición y restituir stock
    await page.getByRole('button', { name: /^Cancelar$/i }).click();
    await expect(page.locator('.swal2-popup')).toBeVisible();
    await page.getByRole('button', { name: /Sí, confirmar/i }).click();

    await expect(page.locator('.swal2-title')).toContainText('¡Éxito!', { timeout: 15_000 });
    await page.locator('.swal2-confirm').click();

    await expect(page.locator('.pedido-detail-header')).toContainText(/Cancelado/i);
    expect(pageErrors, 'No debe haber errores JS sin capturar').toEqual([]);
  });

  test('E2E-04: Panel administrativo recorre Comercios, Usuarios, Repartidores y Transportistas sin errores', async ({ page }) => {
    const pageErrors = [];
    const serverErrors = [];
    page.on('pageerror', (err) => pageErrors.push(err.message));
    page.on('response', (res) => {
      if (res.status() >= 500) serverErrors.push(`${res.status()} ${res.url()}`);
    });

    await loginEnNavegador(page, ACCOUNTS.admin.email, ACCOUNTS.admin.password);
    await expect(page).toHaveURL(/\/dashboard$/, { timeout: 15_000 });
    await expect(page.locator('.topbar-user-role')).toContainText('Administrador');

    await page.goto('/comercios');
    await expect(page.getByText('Urban Shoes').first()).toBeVisible({ timeout: 15_000 });

    // El listado pagina de a 10 y ordena por prioridad: con la base usada por Newman/k6 el admin
    // puede quedar fuera de la pagina 1. El filtro ?q= (busqueda por nombre/email) lo hace independiente de los datos.
    await page.goto('/usuarios?q=admin%40da2back.com');
    await expect(page.getByText('admin@da2back.com').first()).toBeVisible({ timeout: 15_000 });

    await page.goto('/repartidores');
    await expect(page.getByText('Juan Perez').first()).toBeVisible({ timeout: 15_000 });

    await page.goto('/transportistas');
    await expect(page.getByText('Andreani').first()).toBeVisible({ timeout: 15_000 });

    expect(pageErrors, 'Sin errores JS en páginas de administración').toEqual([]);
    expect(serverErrors, 'Sin respuestas 5xx del backend').toEqual([]);
  });

  test('E2E-05: Persistencia tras recarga, logout desde Topbar y revocación del refresh token (SEC-W03)', async ({ page, request }) => {
    await loginEnNavegador(page, ACCOUNTS.comercio.email, ACCOUNTS.comercio.password);
    await expect(page).toHaveURL(/\/dashboard$/, { timeout: 15_000 });

    // Capturar el refreshToken antes del logout y comprobar persistencia tras F5
    const refreshTokenAntes = await page.evaluate(() => localStorage.getItem('logired_refresh_token'));
    expect(refreshTokenAntes).toBeTruthy();

    await page.reload();
    await expect(page).toHaveURL(/\/dashboard$/);
    await expect(page.locator('.topbar-user-name')).toContainText('Urban Shoes');

    // Esperar a que termine la llamada POST /auth/logout al hacer clic en Cerrar sesión
    const logoutPromise = page.waitForResponse(
      (res) => res.url().includes('/logout') && res.request().method() === 'POST',
      { timeout: 10_000 }
    );
    await page.locator('.topbar-logout').click();
    await logoutPromise;

    await expect(page).toHaveURL(/\/$/);
    const tokensDespues = await page.evaluate(() => ({
      token: localStorage.getItem('logired_token'),
      refresh: localStorage.getItem('logired_refresh_token'),
    }));
    expect(tokensDespues.token).toBeNull();
    expect(tokensDespues.refresh).toBeNull();

    // Volver a /dashboard sin sesión debe redirigir al login
    await page.goto('/dashboard');
    await expect(page).toHaveURL(/\/$/);

    // El refresh token anterior quedó revocado en el servidor -> 401
    const refreshRes = await request.post(`${API_URL}/auth/refresh`, {
      data: { refreshToken: refreshTokenAntes },
    });
    expect(refreshRes.status()).toBe(401);
  });

  test('E2E-06: Verificación responsive en viewports 360px, 768px y 1280px (F7)', async ({ page }) => {
    const pageErrors = [];
    page.on('pageerror', (err) => pageErrors.push(err.message));

    const viewports = [
      { width: 360, height: 800, nombre: 'mobile-360' },
      { width: 768, height: 1024, nombre: 'tablet-768' },
      { width: 1280, height: 800, nombre: 'desktop-1280' },
    ];

    for (const vp of viewports) {
      await page.setViewportSize({ width: vp.width, height: vp.height });
      await page.goto('/');
      await expect(page.locator('#email')).toBeVisible();
      await expect(page.getByRole('button', { name: 'Iniciar sesión' })).toBeVisible();

      const overflowLogin = await page.evaluate(
        () => document.documentElement.scrollWidth - window.innerWidth
      );
      expect(overflowLogin, `Desborde horizontal en login (${vp.nombre})`).toBeLessThanOrEqual(2);
    }

    // Autenticado en 1280, 768 y 360
    await page.setViewportSize({ width: 1280, height: 800 });
    await loginEnNavegador(page, ACCOUNTS.comercio.email, ACCOUNTS.comercio.password);
    await expect(page).toHaveURL(/\/dashboard$/, { timeout: 15_000 });

    for (const vp of viewports) {
      await page.setViewportSize({ width: vp.width, height: vp.height });
      await expect(page.locator('.topbar')).toBeVisible();
    }

    expect(pageErrors, 'Sin errores JS al cambiar de viewport').toEqual([]);
  });
});
