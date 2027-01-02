import { test, expect } from '@playwright/test';

test('gobierno en demostración: activo, evaluación, políticas y auditoría sin llamar a la API', async ({ page }) => {
  const calls: string[] = []; page.on('request', request => { if (new URL(request.url()).pathname.startsWith('/api/')) calls.push(request.url()); });
  await page.goto('http://127.0.0.1:4173');
  await expect(page.getByRole('heading', { name: 'orders', exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'M3 Gobierno' }).click();

  // El módulo se carga de forma diferida y Vite lo compila en la primera visita.
  await expect(page.getByRole('tab', { name: 'Activo' })).toBeVisible({ timeout: 20_000 });
  await expect(page.getByText('Resultado por política')).toBeVisible();
  await expect(page.getByRole('img', { name: 'Gráfico de linaje del activo' })).toBeVisible();
  await page.getByLabel('Profundidad').click();
  await page.getByRole('option', { name: '2 niveles' }).click();
  await expect(page.getByText('Origen · nivel 2')).toBeVisible();
  await page.getByRole('button', { name: 'Registrar relación' }).click();
  await page.getByLabel('Otro activo (UUID)').fill('b8e1f3a6-2d4c-4e7b-a9f0-6c5d3b2a1e97');
  await page.getByLabel('Tipo de relación').click();
  await page.getByRole('option', { name: 'Alimenta' }).click();
  await page.getByLabel('Motivo del cambio').fill('Nuevo tablero de ventas');
  await page.getByRole('button', { name: 'Guardar relación' }).click();
  await expect(page.getByText('Relación registrada')).toBeVisible();
  const relaciones = page.getByRole('list', { name: 'Relaciones de linaje vigentes' });
  await expect(relaciones.getByRole('listitem')).toHaveCount(5);
  await relaciones.getByRole('button', { name: 'Retirar la relación Este activo hacia b8e1f3a6' }).click();
  await page.getByLabel('Motivo del retiro').fill('Prueba de retiro');
  await page.getByRole('button', { name: 'Retirar relación' }).click();
  await expect(page.getByText('Relación retirada')).toBeVisible();
  await expect(relaciones.getByRole('listitem')).toHaveCount(4);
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
  const actividad = page.getByRole('group', { name: /Actividad por día/ });
  await actividad.getByRole('button', { name: /: [1-9]\d* evento/ }).last().click();
  await expect(page.getByRole('heading', { name: /^Eventos del (lunes|martes|miércoles|jueves|viernes|sábado|domingo)/ })).toBeVisible();
  expect(calls).toEqual([]);
});
