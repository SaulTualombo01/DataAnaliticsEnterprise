import { render, screen, within, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import type { Grant, WorkContext } from '../src/platform/contracts';
import { ApiError } from '../src/shared/errors';
import { createHttpGateway } from '../src/shared/http';
import { canSource, createSourcesClient } from '../src/modules/catalogo/sources-client';
import type { CredentialState, SourceDetail, SourcesClient } from '../src/modules/catalogo/sources-client';
import { Sources } from '../src/modules/catalogo/Sources';
import { CreateSource, EditSource } from '../src/modules/catalogo/SourceForms';
import { Credentials, CredentialForm, SourceExecution } from '../src/modules/catalogo/SourceOperations';

const project='11111111-1111-4111-8111-111111111111',sourceId='22222222-2222-4222-8222-222222222222',other='33333333-3333-4333-8333-333333333333';
const at='2026-11-21T12:00:00Z';
const source:SourceDetail={id:sourceId,project_id:project,organization_id:other,name:'Ventas',type:'postgresql',status:'enabled',revision:2,created_at:at,updated_at:at,configuration:{host:'db.example.test',port:'5432',database:'ventas'}};
const credential:CredentialState={project_id:project,source_id:sourceId,source_revision:2,credential_revision:1,status:'active',configured:true};
const context:WorkContext={organization_id:other,organization_name:'Empresa',project_id:project,project_name:'Proyecto',project_status:'active',membership_id:other,role_code:'GESTOR_CATALOGO'};
const grants=(...permissions:string[]):Grant[]=>permissions.map(permission=>({permission,scopes:[{resource_scope:'PROJECT',resource_id:null}]}));
const stub=(a:Partial<SourcesClient>)=>a as SourcesClient;
const envelope=(data:unknown)=>({data,meta:{request_id:other}});
const response=(data:unknown)=>new Response(JSON.stringify(envelope(data)),{status:200});
describe('transporte de fuentes',()=>{
  it('sube el File como cuerpo CSV y renueva CSRF sin multipart ni URL de origen',async()=>{
    const file=new File(['id\n1\n'],'clientes.csv',{type:'text/csv'});
    const fetcher=vi.fn<typeof fetch>().mockResolvedValueOnce(response({header_name:'X-CSRF-TOKEN',token:'synthetic'})).mockResolvedValueOnce(response({id:sourceId,project_id:project,size_bytes:file.size,sha256:'0'.repeat(64),encoding:'utf-8',delimiter:',',column_count:1,sampled_rows:1,sample_complete:true,created_at:at}));
    await createHttpGateway(fetcher).sources!.upload(project,file,',');
    expect(fetcher.mock.calls[1][0]).toContain('/csv-files?delimiter=%2C');expect(fetcher.mock.calls[1][1]).toMatchObject({method:'POST',body:file,credentials:'same-origin',cache:'no-store',headers:{'Content-Type':'text/csv; charset=utf-8','X-CSRF-TOKEN':'synthetic'}});
  });
  it('rechaza respuestas de otro proyecto y no construye rutas a partir de IDs inválidos',async()=>{
    const get=vi.fn().mockResolvedValue(envelope({...source,project_id:other})),write=vi.fn(),upload=vi.fn();const api=createSourcesClient({get,write,upload});
    await expect(api.detail(project,sourceId)).rejects.toMatchObject({code:'INVALID_RESPONSE'});
    await expect(api.detail('../otro',sourceId)).rejects.toMatchObject({status:422});expect(get).toHaveBeenCalledTimes(1);
  });
  it('un alcance ASSET no asciende a fuente ni SOURCE a proyecto',()=>{
    expect(canSource([{permission:'m1.sources.create',scopes:[{resource_scope:'SOURCE',resource_id:sourceId}]}],'m1.sources.create')).toBe(false);
    expect(canSource([{permission:'m1.sources.read',scopes:[{resource_scope:'ASSET',resource_id:sourceId}]}],'m1.sources.read',sourceId)).toBe(false);
    expect(canSource([{permission:'m1.sources.read',scopes:[{resource_scope:'SOURCE',resource_id:sourceId}]}],'m1.sources.read',sourceId)).toBe(true);
  });
});
describe('operaciones visibles y formularios',()=>{
  it('el proyecto archivado conserva la lista y oculta registro y escrituras',async()=>{
    const api=stub({list:vi.fn().mockResolvedValue({data:[source],meta:{page_info:{page:1,page_size:25,returned_count:1,has_next:false}}})});
    render(<Sources api={api} context={{...context,project_status:'archived'}} grants={grants('m1.sources.read','m1.sources.create')} expired={vi.fn()} openAsset={vi.fn()}/>);
    await screen.findByText('Ventas');expect(screen.queryByRole('button',{name:'Registrar fuente'})).toBeNull();
  });
  it('probar no concede escribir credenciales y una prueba fallida no se presenta como éxito',async()=>{
    const user=userEvent.setup(),test=vi.fn().mockResolvedValue({project_id:project,source_id:sourceId,source_revision:2,code:'authentication_failed',duration_ms:1,checked_at:at});
    render(<SourceExecution api={stub({test})} source={source} permitted={false} testAllowed grants={[]} expired={vi.fn()} openAsset={vi.fn()}/>);
    expect(screen.queryByRole('button',{name:'Descubrir metadatos'})).toBeNull();await user.click(screen.getByRole('button',{name:'Probar conexión'}));await screen.findByText(/El origen rechazó/);expect(screen.queryByText(/Conexión verificada/)).toBeNull();
  });
  it('MySQL descubre la base configurada sin pedir esquemas y registra con puerto 3306',async()=>{
    const user=userEvent.setup(),mysql=vi.fn().mockResolvedValue({project_id:project,source_id:sourceId,request_id:other,completed_at:at,execution_id:other,tables:[],missing_tables:[]}),postgres=vi.fn();
    const mysqlSource:SourceDetail={...source,type:'mysql',configuration:{host:'db.example.test',port:'3306',database:'ventas'}};
    const view=render(<SourceExecution api={stub({mysql,postgres})} source={mysqlSource} permitted testAllowed={false} grants={[]} expired={vi.fn()} openAsset={vi.fn()}/>);
    expect(screen.queryByLabelText('Esquemas a descubrir')).toBeNull();await user.click(screen.getByRole('button',{name:'Descubrir metadatos'}));
    await waitFor(()=>expect(mysql).toHaveBeenCalledWith(project,sourceId,2,expect.anything()));expect(postgres).not.toHaveBeenCalled();view.unmount();
    const create=vi.fn().mockResolvedValue({id:sourceId,project_id:project,status:'disabled',revision:0,updated_at:at});
    render(<CreateSource api={stub({create})} project={project} expired={vi.fn()} close={vi.fn()} done={vi.fn()}/>);
    await user.type(screen.getByLabelText('Nombre de la fuente'),'Tienda');await user.selectOptions(screen.getByLabelText('Tipo de fuente'),'mysql');
    expect((screen.getByLabelText('Puerto MySQL') as HTMLInputElement).value).toBe('3306');
    await user.type(screen.getByLabelText('Servidor MySQL'),'db.example.test');await user.type(screen.getByLabelText('Base de datos de origen'),'tienda');await user.type(screen.getByLabelText('Motivo del cambio'),'Alta autorizada');
    await user.click(screen.getByRole('button',{name:'Registrar fuente'}));
    await waitFor(()=>expect(create).toHaveBeenCalledWith(project,'Tienda','mysql',{host:'db.example.test',port:'3306',database:'tienda',sslmode:'verify-full'},'Alta autorizada',expect.anything()));
  });
  it('el redescubrimiento muestra tablas nuevas, actualizadas, sin cambios y ausentes',async()=>{
    const t=(asset_id:string,name:string,outcome:'CREATED'|'CHANGED'|'UNCHANGED')=>({asset_id,metadata_version_id:other,namespace:'public',name,column_count:2,constraint_count:1,outcome});
    const postgres=vi.fn().mockResolvedValue({project_id:project,source_id:sourceId,request_id:other,completed_at:at,execution_id:other,
      tables:[t('44444444-4444-4444-8444-444444444444','pedidos','CHANGED'),t('55555555-5555-4555-8555-555555555555','clientes','UNCHANGED'),t('66666666-6666-4666-8666-666666666666','pagos','CREATED')],
      missing_tables:[{asset_id:'77777777-7777-4777-8777-777777777777',metadata_version_id:other,namespace:'public',name:'devoluciones'}]});
    const user=userEvent.setup();
    render(<SourceExecution api={stub({postgres})} source={source} permitted testAllowed={false} grants={[]} expired={vi.fn()} openAsset={vi.fn()}/>);
    await user.click(screen.getByRole('button',{name:'Descubrir metadatos'}));
    await screen.findByText('3 tablas: 1 nuevas, 1 actualizadas y 1 sin cambios. Las descripciones y sinónimos se conservan.');
    expect(screen.getByText('Actualizada (nueva versión)')).toBeTruthy();expect(screen.getByText('Sin cambios')).toBeTruthy();expect(screen.getByText('Nueva')).toBeTruthy();
    expect(screen.getByText(/Ya no aparecen en el origen/)).toBeTruthy();expect(screen.getByText('public.devoluciones')).toBeTruthy();
  });
  it('el cliente rechaza un descubrimiento sin resultado de reconciliación',async()=>{
    const write=vi.fn().mockResolvedValue(envelope({project_id:project,source_id:sourceId,request_id:other,completed_at:at,tables:[]}));
    const api=createSourcesClient({write} as never);
    await expect(api.postgres(project,sourceId,2,['public'])).rejects.toBeInstanceOf(ApiError);
  });
  it('un lector ve el estado sin recibir controles de credenciales',async()=>{
    render(<Credentials api={stub({credentials:vi.fn().mockResolvedValue(credential)})} source={source} writable grants={grants('m1.sources.read')} expired={vi.fn()} changed={vi.fn()}/>);
    await screen.findByText('Disponibles');expect(screen.queryByRole('button',{name:'Reemplazar credenciales'})).toBeNull();
  });
  it('vacía material al enviar aunque falle y no reintenta sin refrescar revisiones',async()=>{
    const user=userEvent.setup(),save=vi.fn().mockRejectedValue(new ApiError(409));
    render(<CredentialForm api={stub({saveCredentials:save})} source={source} credential={credential} expired={vi.fn()} close={vi.fn()} done={vi.fn()}/>);
    await user.type(screen.getByLabelText('Usuario del origen'),'lector');await user.type(screen.getByLabelText('Contraseña del origen'),'NO_RETAIN');await user.type(screen.getByLabelText('Motivo del cambio'),'Acceso autorizado');
    await user.click(screen.getByRole('button',{name:'Guardar credenciales'}));await screen.findByRole('alert');
    expect((screen.getByLabelText('Contraseña del origen') as HTMLInputElement).value).toBe('');expect((screen.getByLabelText('Usuario del origen') as HTMLInputElement).value).toBe('');
    expect((screen.getByRole('button',{name:'Guardar credenciales'}) as HTMLButtonElement).disabled).toBe(true);expect(save).toHaveBeenCalledTimes(1);expect(localStorage.length).toBe(0);expect(sessionStorage.length).toBe(0);
  });
  it('un conflicto de edición conserva propuesta y motivo; la referencia solo cambia explícitamente',async()=>{
    const user=userEvent.setup(),edit=vi.fn().mockRejectedValueOnce(new ApiError(409)).mockResolvedValue({}),detail=vi.fn().mockResolvedValue({...source,revision:3});
    render(<EditSource api={stub({edit,detail})} source={source} expired={vi.fn()} close={vi.fn()} done={vi.fn()}/>);
    await user.clear(screen.getByLabelText('Nombre de la fuente'));await user.type(screen.getByLabelText('Nombre de la fuente'),'Ventas nuevas');await user.type(screen.getByLabelText('Motivo del cambio'),'Corregir nombre');await user.click(screen.getByRole('button',{name:'Guardar fuente'}));await screen.findByRole('alert');
    expect((screen.getByLabelText('Nombre de la fuente') as HTMLInputElement).value).toBe('Ventas nuevas');
    await user.click(screen.getByRole('button',{name:'Actualizar referencia de fuente'}));await screen.findByText(/Referencia actualizada/);await user.click(screen.getByRole('button',{name:'Guardar fuente'}));
    await waitFor(()=>expect(edit).toHaveBeenCalledTimes(2));expect(edit.mock.calls[1][4]).toBe(3);expect(edit.mock.calls[1][5]).toBe('Corregir nombre');
  });
  it('la creación CSV usa una carga explícita y conserva el recibo si falla registrar fuente',async()=>{
    const user=userEvent.setup(),upload=vi.fn().mockResolvedValue({id:sourceId,project_id:project,column_count:2,sampled_rows:1000,sample_complete:false,delimiter:','}),create=vi.fn().mockRejectedValue(new ApiError(503));
    render(<CreateSource api={stub({upload,create})} project={project} expired={vi.fn()} close={vi.fn()} done={vi.fn()}/>);
    await user.selectOptions(screen.getByLabelText('Tipo de fuente'),'csv');await user.type(screen.getByLabelText('Nombre de la fuente'),'CSV clientes');await user.upload(screen.getByLabelText('Archivo CSV'),new File(['id,nombre\n1,A'],'datos.csv',{type:'text/csv'}));await user.click(screen.getByRole('button',{name:'Cargar archivo'}));await screen.findByText(/Archivo cargado/);await user.type(screen.getByLabelText('Motivo del cambio'),'Catalogar archivo');
    await user.click(within(screen.getByRole('dialog')).getByRole('button',{name:'Registrar fuente'}));await screen.findByRole('alert');expect(upload).toHaveBeenCalledTimes(1);expect(create.mock.calls[0][3]).toEqual({file_ref:sourceId,encoding:'utf-8',delimiter:','});expect(screen.getByText(/Archivo cargado/)).toBeTruthy();
  });
  it('descubrimiento CSV indica muestra y abre el activo devuelto',async()=>{
    const user=userEvent.setup(),open=vi.fn(),csv=vi.fn().mockResolvedValue({asset_id:other,metadata_version_id:other,field_count:2,sampled_rows:1000,sample_complete:false,outcome:'created'});
    render(<SourceExecution api={stub({csv})} source={{...source,type:'csv'}} permitted testAllowed={false} grants={grants('m1.assets.read','m1.dictionary.read')} expired={vi.fn()} openAsset={open}/>);
    await user.click(screen.getByRole('button',{name:'Descubrir metadatos'}));await screen.findByText(/los tipos no certifican/);await user.click(screen.getByRole('button',{name:'Abrir diccionario de Ventas'}));expect(open).toHaveBeenCalledWith(other);
  });
  it('sube el JSON con su ruta de colección y su tipo de contenido',async()=>{
    const file=new File(['{"pedidos":[{"id":1}]}'],'pedidos.json',{type:'application/json'}),receipt={id:sourceId,project_id:project,size_bytes:file.size,sha256:'0'.repeat(64),encoding:'utf-8',records_pointer:'/pedidos',field_count:1,sampled_records:1,sample_complete:true,created_at:at};
    const fetcher=vi.fn<typeof fetch>().mockResolvedValueOnce(response({header_name:'X-CSRF-TOKEN',token:'synthetic'})).mockResolvedValueOnce(response(receipt));
    expect(await createHttpGateway(fetcher).sources!.uploadJson(project,file,'/pedidos')).toEqual(receipt);
    expect(fetcher.mock.calls[1][0]).toContain('/json-files?records_pointer=%2Fpedidos');expect(fetcher.mock.calls[1][1]).toMatchObject({method:'POST',body:file,headers:{'Content-Type':'application/json; charset=utf-8','X-CSRF-TOKEN':'synthetic'}});
  });
  it('la creación JSON valida la ruta al escribir y registra la referencia con su ruta',async()=>{
    const user=userEvent.setup(),uploadJson=vi.fn().mockResolvedValue({id:sourceId,project_id:project,records_pointer:'/pedidos',field_count:7,sampled_records:2,sample_complete:true}),create=vi.fn().mockResolvedValue({id:sourceId}),done=vi.fn();
    render(<CreateSource api={stub({uploadJson,create})} project={project} expired={vi.fn()} close={vi.fn()} done={done}/>);
    await user.selectOptions(screen.getByLabelText('Tipo de fuente'),'json');await user.type(screen.getByLabelText('Nombre de la fuente'),'Pedidos');
    const pointer=screen.getByLabelText(/Ruta de la colección/),load=screen.getByRole('button',{name:'Cargar archivo'}) as HTMLButtonElement;
    await user.type(pointer,'pedidos');expect(screen.getByRole('alert').textContent).toMatch(/empieza con/);expect(load.disabled).toBe(true);
    await user.clear(pointer);await user.type(pointer,'/pedidos');expect(screen.queryByRole('alert')).toBeNull();
    await user.upload(screen.getByLabelText('Archivo JSON'),new File(['{"pedidos":[{"id":1}]}'],'pedidos.json',{type:'application/json'}));await user.click(load);await screen.findByText(/7 campos; 2 registros analizados/);
    await user.type(screen.getByLabelText('Motivo del cambio'),'Catalogar');await user.click(within(screen.getByRole('dialog')).getByRole('button',{name:'Registrar fuente'}));
    await waitFor(()=>expect(done).toHaveBeenCalled());expect(uploadJson.mock.calls[0][2]).toBe('/pedidos');expect(create.mock.calls[0].slice(2,4)).toEqual(['json',{file_ref:sourceId,records_pointer:'/pedidos'}]);
  });
  it('un JSON no admitido explica el motivo sin registrar la fuente',async()=>{
    const user=userEvent.setup(),uploadJson=vi.fn().mockRejectedValue(new ApiError(422,'JSON_RECORDS_UNSUPPORTED')),create=vi.fn();
    render(<CreateSource api={stub({uploadJson,create})} project={project} expired={vi.fn()} close={vi.fn()} done={vi.fn()}/>);
    await user.selectOptions(screen.getByLabelText('Tipo de fuente'),'json');await user.upload(screen.getByLabelText('Archivo JSON'),new File(['[1]'],'x.json',{type:'application/json'}));await user.click(screen.getByRole('button',{name:'Cargar archivo'}));
    await screen.findByText(/arreglo de objetos o un solo objeto/);expect((within(screen.getByRole('dialog')).getByRole('button',{name:'Registrar fuente'}) as HTMLButtonElement).disabled).toBe(true);expect(create).not.toHaveBeenCalled();
  });
  it('descubrimiento JSON indica la muestra de registros y abre el activo',async()=>{
    const user=userEvent.setup(),open=vi.fn(),json=vi.fn().mockResolvedValue({asset_id:other,metadata_version_id:other,field_count:7,sampled_records:1000,sample_complete:false,outcome:'created'});
    render(<SourceExecution api={stub({json})} source={{...source,type:'json'}} permitted testAllowed grants={grants('m1.assets.read','m1.dictionary.read')} expired={vi.fn()} openAsset={open}/>);
    expect(screen.queryByRole('button',{name:'Probar conexión'})).toBeNull();
    await user.click(screen.getByRole('button',{name:'Descubrir metadatos'}));await screen.findByText(/no certifican los registros restantes/);await user.click(screen.getByRole('button',{name:'Abrir diccionario de Ventas'}));expect(open).toHaveBeenCalledWith(other);
  });
  it.each(['mysql','json'])('el detalle de una fuente %s ofrece el descubrimiento',async type=>{
    const row={...source,type,configuration:type==='json'?{file_ref:other,records_pointer:''}:source.configuration};
    const list=vi.fn().mockResolvedValue({data:[row],meta:{request_id:other,page_info:{page:1,page_size:25,returned_count:1,has_next:false}}});
    render(<Sources api={stub({list,detail:vi.fn().mockResolvedValue(row),credentials:vi.fn().mockResolvedValue(credential)})} context={context} grants={grants('m1.sources.read','m1.discovery.execute')} expired={vi.fn()} openAsset={vi.fn()}/>);
    await userEvent.setup().click(await screen.findByRole('button',{name:'Gestionar Ventas'}));expect(await screen.findByRole('button',{name:'Descubrir metadatos'})).toBeTruthy();
    if(type==='json')expect(screen.getByText('Documento completo')).toBeTruthy();
  });
});
