import { test, expect } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';

// CP-50 / CA-11.6 — Accesibilidad (WCAG 2.2 AA) con axe-core.
// Criterio de la catedra: sin violaciones CRITICAS. Las "serious" se registran como
// anotacion en el reporte para tratarlas (no bloquean) y queda el detalle adjunto.

const PASSWORD = process.env.SEED_PASSWORD || 'admin123';
const TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'];
const VIEWPORTS = [
  { width: 360, height: 800, nombre: 'mobile-360' },
  { width: 768, height: 1024, nombre: 'tablet-768' },
  { width: 1280, height: 800, nombre: 'desktop-1280' },
];

function resumen(violaciones) {
  return violaciones.map((v) => `${v.impact}: ${v.id} (${v.nodes.length} nodos) - ${v.help}`);
}

async function analizar(page, testInfo, nombre) {
  const resultado = await new AxeBuilder({ page }).withTags(TAGS).analyze();
  await testInfo.attach(`axe-${nombre}.json`, {
    body: JSON.stringify(resultado.violations, null, 2),
    contentType: 'application/json',
  });
  const criticas = resultado.violations.filter((v) => v.impact === 'critical');
  const serias = resultado.violations.filter((v) => v.impact === 'serious');
  if (serias.length) {
    testInfo.annotations.push({ type: `axe-serious-${nombre}`, description: resumen(serias).join(' | ') });
  }
  expect(criticas, `Violaciones criticas de accesibilidad en ${nombre}:\n${resumen(criticas).join('\n')}`).toEqual([]);
}

test.describe('LogiRed - Accesibilidad (axe-core, WCAG 2.2 AA)', () => {
  for (const vp of VIEWPORTS) {
    test(`A11Y-01: login sin violaciones criticas a ${vp.width}px`, async ({ page }, testInfo) => {
      await page.setViewportSize({ width: vp.width, height: vp.height });
      await page.goto('/');
      await expect(page.locator('#email')).toBeVisible();
      await analizar(page, testInfo, `login-${vp.nombre}`);
    });
  }

  test('A11Y-02: dashboard autenticado (COMERCIO) sin violaciones criticas', async ({ page }, testInfo) => {
    await page.goto('/');
    await page.fill('#email', 'urbanshoes@da2back.com');
    await page.fill('#password', PASSWORD);
    await page.getByRole('button', { name: 'Iniciar sesión' }).click();
    await expect(page).toHaveURL(/\/dashboard$/, { timeout: 15_000 });
    await expect(page.locator('.topbar')).toBeVisible();
    await analizar(page, testInfo, 'dashboard-comercio');
  });
});
