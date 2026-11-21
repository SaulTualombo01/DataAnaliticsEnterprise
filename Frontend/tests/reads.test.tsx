import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { ReadCsv } from '../src/modules/lecturas/ReadCsv';
import { createReadClient } from '../src/modules/lecturas/client';
import type { ReadClient, ReadReceipt, ReadResult } from '../src/modules/lecturas/client';
import type { Field } from '../src/shared/contracts';
import { ContentGrants } from '../src/platform/ContentGrants';
import type { PlatformClient } from '../src/platform/client';
import type { Member } from '../src/platform/contracts';
import { ApiError } from '../src/shared/errors';
const id='11111111-1111-4111-8111-111111111111',other='22222222-2222-4222-8222-222222222222',at='2026-11-21T12:00:00Z';
const field={id,project_id:id,asset_id:id,metadata_version_id:id,name:'nota',position:1,path:'nota',logical_type:'string',native_type:'csv:text',nullable:true,status:'active',organization_id:other,business_description:null} as Field;
const receipt:ReadReceipt={read_id:id,execution_id:id,origin_request_id:id,project_id:id,organization_id:other,source_id:id,asset_id:id,metadata_version_id:id,field_ids:[id],observed_at:at,mode:'live',execution_state:'COMPLETED',scope:{kind:'asset',complete:true,partial_reason:null},counts:{returned_rows:1,expected_rows:1,serialized_bytes:0,coverage_ratio:1},capture:null,representation:'raw_cells_v1'};
const records=[{row_number:1,values:[{field_id:id,state:'VALUE' as const,raw_value:'DATO_SINTETICO'}]}];
const result:ReadResult={read:{...receipt,counts:{...receipt.counts,serialized_bytes:new TextEncoder().encode(JSON.stringify(records)).length}},records};
describe('lectura autorizada y contexto',()=>{
  it('no lee automáticamente; oculta filas explícitamente y conserva solo el recibo',async()=>{
    const user=userEvent.setup(),create=vi.fn().mockResolvedValue(result);
    render(<ReadCsv api={{create,receipt:vi.fn()}} project={id} asset={id} version={id} fields={[field]} canCreate canReceipt expired={vi.fn()}/>);
    expect(create).not.toHaveBeenCalled();await user.click(screen.getByRole('button',{name:'Leer contenido CSV'}));await screen.findByText('DATO_SINTETICO');await user.click(screen.getByRole('button',{name:'Ocultar contenido leído'}));expect(screen.queryByText('DATO_SINTETICO')).toBeNull();expect(screen.getByText(/Recibo:/)).toBeTruthy();expect(localStorage.length).toBe(0);expect(sessionStorage.length).toBe(0);
  });
  it('no presenta un parcial como lectura completa y limpia contenido si se revoca acceso',async()=>{
    const user=userEvent.setup(),create=vi.fn().mockResolvedValueOnce({...result,read:{...result.read,execution_state:'FAILED',scope:{kind:'asset',complete:false,partial_reason:'ROW_LIMIT'},counts:{...result.read.counts,expected_rows:null,coverage_ratio:null}}}).mockRejectedValueOnce(new ApiError(403));
    render(<ReadCsv api={{create,receipt:vi.fn()}} project={id} asset={id} version={id} fields={[field]} canCreate canReceipt={false} expired={vi.fn()}/>);
    await user.click(screen.getByRole('button',{name:'Leer contenido CSV'}));await screen.findByText('Lectura incompleta');expect(screen.queryByText('Lectura completa')).toBeNull();await user.click(screen.getByRole('button',{name:'Leer contenido CSV'}));await screen.findByRole('alert');expect(screen.queryByText('DATO_SINTETICO')).toBeNull();
  });
  it('un permiso de recibos no muestra controles de lectura de contenido',async()=>{
    const user=userEvent.setup(),get=vi.fn().mockResolvedValue(result.read);
    render(<ReadCsv api={{create:vi.fn(),receipt:get}} project={id} asset={id} version={id} fields={[field]} canCreate={false} canReceipt expired={vi.fn()}/>);
    expect(screen.queryByRole('button',{name:'Leer contenido CSV'})).toBeNull();await user.type(screen.getByLabelText('Identificador del recibo de lectura'),id);await user.click(screen.getByRole('button',{name:'Consultar recibo'}));await screen.findByText('Lectura completa');expect(screen.queryByText('DATO_SINTETICO')).toBeNull();
  });
  it('rechaza contenido de otro activo y conteos que no corresponden a los bytes canónicos',async()=>{
    const post=vi.fn().mockResolvedValueOnce({data:{...result,read:{...result.read,asset_id:other}}}).mockResolvedValueOnce({data:{...result,read:{...result.read,counts:{...result.read.counts,serialized_bytes:2}}}});
    const api=createReadClient({get:vi.fn(),post});const request={asset_id:id,metadata_version_id:id,field_ids:[id],mode:'live' as const,max_rows:10,max_bytes:10000,timeout_ms:15000};
    await expect(api.create(id,request)).rejects.toMatchObject({code:'INVALID_RESPONSE'});await expect(api.create(id,request)).rejects.toMatchObject({code:'INVALID_RESPONSE'});
  });
  it('consulta de recibo no acepta el recibo de otro activo dentro del proyecto',async()=>{
    const api=createReadClient({get:vi.fn().mockResolvedValue({data:{...receipt,asset_id:other}}),post:vi.fn()});await expect(api.receipt(id,id,id)).rejects.toMatchObject({code:'INVALID_RESPONSE'});
  });
});
describe('concesiones explícitas',()=>{
  it('no presupone permisos seleccionados y envía solo los elegidos por el administrador',async()=>{
    const user=userEvent.setup(),grantContent=vi.fn().mockResolvedValue([]);
    const api={contentGrants:vi.fn().mockResolvedValue({data:[],meta:{page_info:{page:1,page_size:25,returned_count:0,has_next:false}}}),grantContent} as unknown as PlatformClient;
    const member={id,user_id:other,organization_id:id,project_id:id,current_assignment_id:id,status:'active'} as Member;
    render(<ContentGrants api={api} org={id} project={id} member={member} activeProject permissions={['tc.company.roles.assign']} expired={vi.fn()} notify={vi.fn()} close={vi.fn()}/>);
    await user.click(screen.getByRole('button',{name:'Conceder acceso a contenido'}));const dialog=screen.getByRole('dialog',{name:'Conceder acceso a contenido'});
    expect((within(dialog).getByLabelText('Crear lecturas') as HTMLInputElement).checked).toBe(false);await user.type(within(dialog).getByLabelText('Identificador del recurso de contenido'),id);await user.click(within(dialog).getByLabelText('Consultar recibos sin filas'));await user.type(within(dialog).getByLabelText('Motivo del cambio'),'Recibos autorizados');await user.click(within(dialog).getByRole('button',{name:'Confirmar concesiones'}));
    await waitFor(()=>expect(grantContent).toHaveBeenCalledTimes(1));expect(grantContent.mock.calls[0][5]).toEqual(['tc13.reads.receipts.read']);
  });
});
