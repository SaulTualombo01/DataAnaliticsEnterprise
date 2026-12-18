import { test, expect } from '@playwright/test';

test('gobierno en demostración: activo, evaluación, políticas y auditoría sin llamar a la API', async ({ page }) => {
  const calls: string[] = []; page.on('request', request => { if (new URL(request.url()).pathname.startsWith('/api/')) calls.push(request.url()); });
  await page.goto('http://127.0.0.1:4173');
  await expect(page.getByRole('heading', { name: 'orders', exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'M3 Gobierno' }).click();

  await expect(page.getByRole('tab', { name: 'Activo' })).toBeVisible();
  await expect(page.getByText('Resultado por política')).toBeVisible();
  await expect(page.getByLabel('Linaje directo del activo')).toBeVisible();
  await expect(page.getByText('Activo registrado en el catálogo')).toBeVisible();

  await page.getByRole('button', { name: 'Evaluar ahora' }).click();
  await expect(page.getByText('Cumplimiento evaluado')).toBeVisible();

  await page.getByRole('tab', { name: 'Políticas' }).click();
  await expect(page.getByText('Retención de pedidos')).toBeVisible();
  await page.getByRole('button', { name: 'Activar' }).first().click();
  await page.getByRole('button', { name: 'Confirmar' }).click();
  await expect(page.getByText('Indica el motivo del cambio')).toBeVisible();

  await page.getByRole('tab', { name: 'Auditoría' }).click();
  await expect(page.getByRole('table', { name: 'Eventos de auditoría del proyecto' })).toBeVisible();
  const actividad = page.getByRole('group', { name: /Actividad por día/ });
  await actividad.getByRole('button', { name: /: [1-9]\d* evento/ }).last().click();
  await expect(page.getByRole('heading', { name: /^Eventos del (lunes|martes|miércoles|jueves|viernes|sábado|domingo)/ })).toBeVisible();
  expect(calls).toEqual([]);
});
