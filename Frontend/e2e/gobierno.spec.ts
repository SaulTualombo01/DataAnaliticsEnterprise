import { test, expect } from '@playwright/test';

test('gobierno en demostración: activo, evaluación, políticas y auditoría sin llamar a la API', async ({ page }) => {
  const calls: string[] = []; page.on('request', request => { if (new URL(request.url()).pathname.startsWith('/api/')) calls.push(request.url()); });
  await page.goto('http://127.0.0.1:4173');
  await expect(page.getByRole('heading', { name: 'orders', exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'M3 Gobierno' }).click();

  await expect(page.getByRole('tab', { name: 'Activo' })).toBeVisible();
  await expect(page.getByText('Resultado por política')).toBeVisible();
  await expect(page.getByRole('img', { name: 'Gráfico de linaje del activo' })).toBeVisible();
  await page.getByLabel('Profundidad').click();
  await page.getByRole('option', { name: '2 niveles' }).click();
  await expect(page.getByText('Origen · nivel 2')).toBeVisible();
  await expect(page.getByText('Activo registrado en el catálogo')).toBeVisible();

  await page.getByRole('button', { name: 'Evaluar ahora' }).click();
  await expect(page.getByText('Cumplimiento evaluado')).toBeVisible();

  await page.getByRole('button', { name: 'Ver versiones' }).click();
  await page.getByRole('button', { name: 'Comparar' }).click();
  await expect(page.getByRole('table', { name: 'Cambios de la versión 1 a la 2' })).toBeVisible();

  await page.getByRole('tab', { name: 'Políticas' }).click();
  await expect(page.getByText('Retención de pedidos')).toBeVisible();
  await page.getByRole('button', { name: 'Activar' }).first().click();
  await page.getByRole('button', { name: 'Confirmar' }).click();
  await expect(page.getByText('Indica el motivo del cambio')).toBeVisible();
  await page.getByRole('button', { name: 'Cancelar' }).click();

  const fila = page.getByRole('listitem').filter({ hasText: 'Retención de pedidos' });
  await fila.getByRole('button', { name: 'Ver detalle' }).click();
  await fila.getByRole('button', { name: 'Agregar regla' }).click();
  await fila.getByLabel('Tipo de regla').click();
  await page.getByRole('option', { name: 'Exige un responsable' }).click();
  await fila.getByLabel('Motivo del cambio').fill('Toda retención necesita un responsable');
  await fila.getByRole('button', { name: 'Guardar regla' }).click();
  await expect(fila.getByRole('list', { name: 'Reglas de la política' }).getByText('Exige un responsable')).toBeVisible();
  await expect(page.getByText('Regla agregada')).toBeVisible();

  await page.getByRole('tab', { name: 'Auditoría' }).click();
  await expect(page.getByRole('table', { name: 'Eventos de auditoría del proyecto' })).toBeVisible();
  await expect(page.locator('.recharts-bar-rectangle').first()).toBeVisible();
  expect(calls).toEqual([]);
});
