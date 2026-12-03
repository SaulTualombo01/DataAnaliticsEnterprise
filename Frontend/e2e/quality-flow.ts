import {expect, type Page} from '@playwright/test';
const csv = 'id,correo,edad\n1,ana@example.test,20\n1,,200\n2,luis@example.test,25\n';
export async function upload(page: Page) {
    await page.getByRole('button', {name:'Subir CSV', exact:true}).click();
    const dialog = page.locator('dialog[open]');
    await dialog.getByLabel('Archivo CSV', {exact:true}).setInputFiles({name:'clientes.csv',mimeType:'text/csv',buffer:Buffer.from(csv)});
    await dialog.getByRole('button', {name:'Revisar archivo',exact:true}).click();
    await expect(dialog.getByRole('heading', {name:'Revisión de columnas'})).toBeVisible();
    await dialog.getByLabel('Tipo de edad', {exact:true}).selectOption('NUMBER');
    await dialog.getByRole('button', {name:'Importar CSV',exact:true}).click();
    await expect(dialog).toHaveCount(0);
    await expect(page.getByLabel('Archivo para analizar').locator('option')).toHaveCount(1);
}
export async function rule(page: Page, name: string, kind: string, field: string) {
    await page.getByRole('button', {name:'Reglas',exact:true}).click();
    await page.getByRole('button', {name:'+ Crear regla',exact:true}).click();
    const dialog = page.getByRole('dialog', {name:'Crear regla',exact:true});
    await dialog.getByLabel('Nombre de la regla', {exact:true}).fill(name);
    await dialog.getByRole('combobox', {name:'Qué evaluar',exact:true}).selectOption(kind);
    await dialog.getByRole('checkbox', {name:field,exact:true}).check();
    await dialog.getByLabel('Umbral mínimo (%)', {exact:true}).fill('100');
    await dialog.getByRole('button', {name:'Crear regla',exact:true}).click();
    await expect(dialog).toHaveCount(0);
    await expect(page.getByRole('table').getByText(name,{exact:true})).toBeVisible();
}
export async function evaluate(page: Page, name: string) {
    await page.getByRole('button', {name:'Evaluaciones',exact:true}).click();
    await page.getByRole('button', {name:/Nueva evaluación/}).click();
    const dialog = page.getByRole('dialog', {name:'Nueva evaluación',exact:true});
    await dialog.getByRole('button', {name:'Continuar a reglas',exact:true}).click();
    await dialog.getByRole('checkbox', {name:new RegExp(name)}).check();
    await dialog.getByRole('button', {name:'Revisar evaluación',exact:true}).click();
    await dialog.getByRole('button', {name:'Iniciar evaluación',exact:true}).click();
    await expect(dialog).toHaveCount(0);
    await expect(page.getByRole('region', {name:'Detalle de evaluación'})).toContainText('Completada');
}
