import { expect, test } from '@playwright/test';

test('el modo oscuro se conserva al recargar y sigue al equipo si no hay elección', async ({ page }) => {
  const oscuro = () => page.evaluate(() => document.documentElement.classList.contains('dark'));
  await page.emulateMedia({ colorScheme: 'dark' });
  await page.goto('/');
  await expect(page.getByRole('button', { name: 'Cambiar a modo claro' })).toBeVisible();
  expect(await oscuro()).toBe(true);
  await page.emulateMedia({ colorScheme: 'light' });
  await expect.poll(oscuro).toBe(false);
  await page.getByRole('button', { name: 'Cambiar a modo oscuro' }).click();
  await page.reload();
  await expect(page.getByRole('button', { name: 'Cambiar a modo claro' })).toBeVisible();
  expect(await oscuro()).toBe(true);
});
