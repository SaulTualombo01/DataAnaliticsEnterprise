import {expect, test, type Page} from '@playwright/test';
import {upload, rule, evaluate} from './e2e/quality-flow';

async function loginQuality(page: Page, email: string | undefined, project: string) {
    const password = process.env.QUALITY_E2E_PASSWORD;
    if (!email || !password || !process.env.API_PROXY_TARGET) throw new Error('Ejecuta tools/Verificar-Calidad.ps1 -Navegador para preparar la base aislada.');
    await page.goto('/');
    await page.locator('input[name=email]').fill(email);
    await page.locator('input[name=password]').fill(password);
    await page.getByRole('button',{name:'Iniciar sesión',exact:true}).click();
    await page.getByRole('button',{name:`Trabajar en ${project}`,exact:true}).click();
    await expect(page.getByText('Proyecto de trabajo seleccionado.',{exact:true})).toBeVisible();
    await page.getByRole('button',{name:'M2 Calidad',exact:true}).click();
}

test('Calidad real conserva reglas tras recargar y acumula dimensiones en PostgreSQL', async ({page}) => {
    const errors: string[] = []; page.on('pageerror', error => errors.push(error.message));
    await loginQuality(page,process.env.QUALITY_E2E_EMAIL,'Calidad navegador');
    await expect(page.getByRole('heading',{name:'Comienza con un archivo CSV'})).toBeVisible();
    await upload(page);
    await rule(page,'Identificador único','UNIQUE_KEY','id');
    await evaluate(page,'Identificador único');
    await page.reload();
    await page.getByRole('button',{name:'M2 Calidad',exact:true}).click();
    await page.getByRole('button',{name:'Reglas',exact:true}).click();
    await expect(page.getByRole('table')).toContainText('Identificador único');
    await rule(page,'Correo válido','EMAIL','correo');
    await evaluate(page,'Correo válido');
    await page.getByRole('button',{name:'Panel',exact:true}).click();
    const board = page.getByLabel('Indicadores de las seis dimensiones');
    await expect(board.getByRole('region',{name:'Unicidad',exact:true})).toContainText('66,67 %');
    await expect(board.getByRole('region',{name:'Validez',exact:true})).toContainText('66,67 %');
    await page.screenshot({path:'test-results/quality-real-dashboard.png',fullPage:true});
    await page.getByRole('navigation',{name:'Vistas de calidad'}).getByRole('button',{name:'Incidencias',exact:true}).click();
    await expect(page.getByRole('table').getByRole('row')).toHaveCount(3);
    await expect(page.getByText('ana@example.test',{exact:true})).toHaveCount(0);
    await page.getByRole('button',{name:'Ver evidencia',exact:true}).first().click();
    await expect(page.getByRole('dialog',{name:'Evidencia de la incidencia',exact:true})).toBeVisible();
    await page.keyboard.press('Escape');
    await page.getByRole('button',{name:'Evaluaciones',exact:true}).click();
    await page.getByRole('button',{name:'Eliminar análisis',exact:true}).first().click();
    await page.getByRole('dialog',{name:'Eliminar análisis',exact:true}).getByRole('button',{name:'Eliminar definitivamente',exact:true}).click();
    await expect(page.getByRole('table').getByRole('row')).toHaveCount(2);
    await page.goto(process.env.API_PROXY_TARGET! + '/swagger-ui/index.html');
    await expect(page.getByRole('heading',{name:/M2 Calidad/})).toBeVisible();
    await expect(page.locator('.opblock')).toHaveCount(19);
    expect(errors).toEqual([]);
});

test('un CSV anterior habilita correo y rango numérico sin volver a subirlo', async ({page}) => {
    await loginQuality(page,process.env.QUALITY_E2E_LEGACY_EMAIL,'Calidad heredada QA');
    await expect(page.getByLabel('Archivo para analizar').locator('option')).toHaveCount(1);
    await rule(page,'Correo desde CSV anterior','EMAIL','correo');
    await evaluate(page,'Correo desde CSV anterior');
    await page.getByRole('button',{name:'Reglas',exact:true}).click();
    await page.getByRole('button',{name:'+ Crear regla',exact:true}).click();
    const dialog = page.getByRole('dialog',{name:'Crear regla',exact:true});
    await dialog.getByLabel('Nombre de la regla',{exact:true}).fill('Edad desde CSV anterior');
    await dialog.getByRole('combobox',{name:'Qué evaluar',exact:true}).selectOption('NUMBER_RANGE');
    await expect(dialog.getByRole('checkbox',{name:'edad',exact:true})).toBeEnabled();
    await expect(dialog.getByRole('checkbox',{name:'correo',exact:true})).toBeDisabled();
    await dialog.getByRole('checkbox',{name:'edad',exact:true}).check();
    await dialog.getByLabel('Mínimo',{exact:true}).fill('0');
    await dialog.getByLabel('Máximo',{exact:true}).fill('120');
    await dialog.getByLabel('Umbral mínimo (%)',{exact:true}).fill('100');
    await dialog.screenshot({path:'test-results/quality-legacy-rule-types.png'});
    await dialog.getByRole('button',{name:'Crear regla',exact:true}).click();
    await expect(dialog).toHaveCount(0);
    await evaluate(page,'Edad desde CSV anterior');
    await expect(page.getByRole('region',{name:'Detalle de evaluación'})).toContainText('50,00 %');
    await expect(page.getByLabel('Archivo para analizar').locator('option')).toHaveCount(1);
});
