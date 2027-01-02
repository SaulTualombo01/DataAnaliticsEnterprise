import { test, expect } from '@playwright/test';
import type { APIRequestContext, Page } from '@playwright/test';
import { mkdir, writeFile } from 'node:fs/promises';

test.skip(process.env.M108_ENABLED!=='true','Requiere el entorno aislado TIC_VERIFY_M108=true de tools/verificar_tc10.py');
async function csrf(api:APIRequestContext){return (await (await api.get('/api/v1/auth/csrf')).json()).data;}
async function write(api:APIRequestContext,url:string,data:unknown,method:'POST'|'PUT'='POST'){
  const t=await csrf(api);const r=await api.fetch(url,{method,data,headers:{[t.header_name]:t.token}});
  expect(r.status(),url+': '+await r.text()).toBeLessThan(400);return (await r.json()).data;
}
async function loginApi(api:APIRequestContext){const t=await csrf(api);const r=await api.post('/api/v1/auth/login',{form:{email:process.env.TC10_ROOT_EMAIL!,password:process.env.TC10_ROOT_PASSWORD!},headers:{[t.header_name]:t.token}});expect(r.status()).toBe(200);}
async function reason(page:Page){await page.getByRole('dialog').getByLabel('Motivo del cambio').fill('Operación sintética del recorrido M1-08');}
async function create(page:Page,name:string,type:'csv'|'postgresql'){
  await page.getByRole('button',{name:'Registrar fuente',exact:true}).click();
  await page.getByLabel('Nombre de la fuente').fill(name);await page.getByLabel('Tipo de fuente').selectOption(type);
}
async function confirm(page:Page,label:string){await reason(page);await page.getByRole('dialog').getByRole('button',{name:label,exact:true}).click();await expect(page.getByRole('dialog')).toHaveCount(0);}
test('flujo real M1: CSV, credenciales, PostgreSQL, diccionario y archivo',async({browser,baseURL})=>{
  const root=await browser.newContext({baseURL}),employee=await browser.newContext({baseURL});
  const page=await employee.newPage();const captures:unknown[]=[];const pending:Promise<void>[]=[];
  try{
    await loginApi(root.request);
    const org=await write(root.request,'/api/v1/admin/organizations',{name:'Empresa M108',reason:'Piloto sintético M108'});
    const project=await write(root.request,`/api/v1/organizations/${org.id}/projects`,{name:'Catálogo M108',reason:'Proyecto sintético M108'});
    const email='catalogador.m108@example.test';const invitation=await write(root.request,`/api/v1/organizations/${org.id}/invitations`,{email,display_name:'Catalogador M108',reason:'Participación sintética M108'});
    const account=await write(employee.request,'/api/v1/auth/invitations/accept',{activation_token:invitation.activation_token,new_password:process.env.TC10_TEST_PASSWORD!});
    const member=await write(root.request,`/api/v1/organizations/${org.id}/projects/${project.id}/memberships`,{user_id:account.id,reason:'Miembro sintético M108'});
    await write(root.request,`/api/v1/organizations/${org.id}/projects/${project.id}/memberships/${member.id}/role`,{role_code:'GESTOR_CATALOGO',expected_assignment_id:null,scopes:[{resource_scope:'PROJECT',resource_id:null}],reason:'Rol funcional M108'},'PUT');
    page.on('response',r=>{if(r.url().includes('/postgres-discoveries'))pending.push((async()=>{captures.push({status:r.status(),schema:r.status()>=400?'Problem':'DiscoveryResponse',body:await r.json(),request_id_header:r.headers()['x-request-id']});})());});
    await page.goto('/');await page.getByLabel('Correo electrónico').fill(email);await page.getByLabel('Contraseña',{exact:true}).fill(process.env.TC10_TEST_PASSWORD!);await page.getByRole('button',{name:'Iniciar sesión',exact:true}).click();await page.getByRole('button',{name:'Trabajar en Catálogo M108'}).click();
    await expect(page.getByRole('heading',{name:'Fuentes del proyecto'})).toBeVisible();
    await create(page,'Clientes CSV','csv');await page.getByLabel('Archivo CSV',{exact:true}).setInputFiles({name:'clientes.csv',mimeType:'text/csv',buffer:Buffer.from('id,nombre,activo\n1,Ana,true\n2,Luis,false\n')});await page.getByRole('button',{name:'Cargar archivo',exact:true}).click();await expect(page.getByText(/Archivo cargado:/)).toBeVisible();await confirm(page,'Registrar fuente');
    await expect(page.getByRole('heading',{name:'Clientes CSV',exact:true})).toBeVisible();await page.getByRole('button',{name:'Habilitar fuente',exact:true}).click();await confirm(page,'Habilitar fuente');await page.getByRole('button',{name:'Descubrir metadatos',exact:true}).click();await expect(page.getByRole('heading',{name:'Metadatos disponibles'})).toBeVisible();await page.getByRole('button',{name:'Abrir diccionario de Clientes CSV'}).click();await expect(page.getByRole('heading',{name:'Clientes CSV',exact:true})).toHaveCount(2);await expect(page.getByRole('table',{name:/Campos de Clientes CSV/})).toBeVisible();
    await mkdir('test-results/real',{recursive:true});await page.screenshot({path:'test-results/real/m108-csv.png',fullPage:true});
    await create(page,'Origen PostgreSQL','postgresql');await page.getByLabel('Servidor PostgreSQL').fill('127.0.0.1');await page.getByLabel('Puerto PostgreSQL').fill(process.env.M108_ORIGIN_PORT!);await page.getByLabel('Base de datos de origen').fill('m108_origin');await page.getByLabel('Protección de conexión').selectOption('disable');await confirm(page,'Registrar fuente');
    await page.getByRole('button',{name:'Configurar credenciales',exact:true}).click();await page.getByLabel('Usuario del origen').fill('m108_reader');await page.getByLabel('Contraseña del origen').fill(process.env.M108_ORIGIN_PASSWORD!);await confirm(page,'Guardar credenciales');await expect(page.getByLabel('Contraseña del origen')).toHaveCount(0);
    await page.getByRole('button',{name:'Habilitar fuente',exact:true}).click();await confirm(page,'Habilitar fuente');await page.getByRole('button',{name:'Probar conexión',exact:true}).click();await expect(page.getByText(/Conexión verificada/)).toBeVisible();
    const list=await (await employee.request.get(`/api/v1/projects/${project.id}/sources`)).json();const pgSource=list.data.find((s:{type:string})=>s.type==='postgresql');const discoveryUrl=`/api/v1/projects/${project.id}/sources/${pgSource.id}/postgres-discoveries`;
    async function rejected(api:APIRequestContext,body:unknown,status:number,secure=true){const t=secure?await csrf(api):null;const r=await api.post(discoveryUrl,{data:body,headers:t?{[t.header_name]:t.token}:{}});expect(r.status()).toBe(status);captures.push({schema:'Problem',status:r.status(),body:await r.json(),request_id_header:r.headers()['x-request-id']});}
    await rejected(employee.request,{expected_revision:0,schemas:['public']},409);await rejected(employee.request,{expected_revision:pgSource.revision,schemas:['public'],actor:'otro'},422);await rejected(employee.request,{expected_revision:pgSource.revision,schemas:['public']},403,false);
    const anon=await browser.newContext({baseURL});try{await rejected(anon.request,{expected_revision:pgSource.revision,schemas:['public']},401);}finally{await anon.close();}
    const rootToken=await csrf(root.request);const rootDenied=await root.request.post(discoveryUrl,{data:{expected_revision:pgSource.revision,schemas:['public']},headers:{[rootToken.header_name]:rootToken.token}});expect([403,404]).toContain(rootDenied.status());captures.push({schema:'Problem',status:rootDenied.status(),body:await rootDenied.json(),request_id_header:rootDenied.headers()['x-request-id']});
    await page.getByRole('button',{name:'Descubrir metadatos',exact:true}).click();await expect(page.getByRole('heading',{name:'Metadatos disponibles'})).toBeVisible();await page.getByRole('button',{name:'Abrir diccionario de items'}).click();await expect(page.getByRole('heading',{name:'items',exact:true})).toBeVisible();expect(await page.locator('body').innerText()).not.toContain('M108_NEVER_COPY_ROW');await page.screenshot({path:'test-results/real/m108-postgres.png',fullPage:true});
    const again=await csrf(employee.request);const rediscovery=await employee.request.post(discoveryUrl,{data:{expected_revision:pgSource.revision,schemas:['public']},headers:{[again.header_name]:again.token}});expect(rediscovery.status()).toBe(201);
    const rediscovered=await rediscovery.json();expect(rediscovered.data.tables.map((t:{outcome:string})=>t.outcome)).toEqual(['UNCHANGED']);expect(rediscovered.data.missing_tables).toEqual([]);captures.push({schema:'DiscoveryResponse',status:201,body:rediscovered,request_id_header:rediscovery.headers()['x-request-id']});
    await page.getByRole('button',{name:'Editar fuente',exact:true}).click();await page.getByLabel('Nombre de la fuente').fill('Origen PostgreSQL verificado');await confirm(page,'Guardar fuente');await expect(page.getByRole('heading',{name:'Origen PostgreSQL verificado',exact:true})).toBeVisible();
    await page.getByRole('button',{name:'Retirar credenciales',exact:true}).click();await confirm(page,'Retirar credenciales');await expect(page.getByRole('region',{name:'Detalle de la fuente'}).getByText('Retiradas',{exact:true})).toBeVisible();
    await page.setViewportSize({width:390,height:844});await create(page,'Formulario móvil','postgresql');await expect(page.getByRole('dialog')).toBeVisible();await page.screenshot({path:'test-results/real/m108-mobile.png',fullPage:true});await page.keyboard.press('Escape');await expect(page.getByRole('dialog')).toHaveCount(0);
    expect(await page.evaluate(()=>({local:localStorage.length,session:sessionStorage.length}))).toEqual({local:0,session:0});
    const current=await (await root.request.get(`/api/v1/organizations/${org.id}/projects/${project.id}`)).json();await write(root.request,`/api/v1/organizations/${org.id}/projects/${project.id}/archivals`,{expected_revision:current.data.revision,reason:'Archivo sintético M108'});
    await page.getByRole('button',{name:'Actualizar acceso',exact:true}).click();await expect(page.getByText(/Proyecto de trabajo archivado:/)).toBeVisible();await expect(page.getByRole('button',{name:'Registrar fuente',exact:true})).toHaveCount(0);await page.getByRole('button',{name:'Gestionar Clientes CSV'}).click();await expect(page.getByRole('button',{name:'Habilitar fuente',exact:true})).toHaveCount(0);await expect(page.getByRole('button',{name:'Descubrir metadatos',exact:true})).toHaveCount(0);
    await Promise.all(pending);expect(captures.length).toBeGreaterThan(0);await writeFile('test-results/m108-contracts.json',JSON.stringify(captures,null,2));
  }finally{await employee.close();await root.close();}
});
