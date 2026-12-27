import type { Envelope } from '../../shared/contracts';
import { ApiError, UUID } from '../../shared/errors';
export type Cell={field_id:string;state:'VALUE'|'NULL'|'MISSING'|'PARSE_ERROR';raw_value:string|null};
export type Row={row_number:number;values:Cell[]};
export type ReadReceipt={read_id:string;execution_id:string;origin_request_id:string;organization_id:string;project_id:string;source_id:string;asset_id:string;metadata_version_id:string;field_ids:string[];observed_at:string;mode:'live';execution_state:'COMPLETED'|'FAILED';scope:{kind:'asset';complete:boolean;partial_reason:null|'ROW_LIMIT'|'BYTE_LIMIT'|'TIMEOUT'|'SOURCE_INCOMPLETE'};counts:{returned_rows:number;expected_rows:number|null;serialized_bytes:number;coverage_ratio:number|null};capture:null;representation:'raw_cells_v1'};
export type ReadResult={read:ReadReceipt;records:Row[]};
export type ReadRequest={asset_id:string;metadata_version_id:string;field_ids:string[];mode:'live';max_rows:number;max_bytes:number;timeout_ms:number};
export type ReadTransport={get<T>(path:string,signal?:AbortSignal):Promise<Envelope<T>>;post<T>(path:string,body:unknown,signal?:AbortSignal):Promise<Envelope<T>>};
const id=(s:string)=>{if(!UUID.test(s))throw new ApiError(422);return s;};
function valid(test:unknown):asserts test{if(!test)throw new ApiError(502,'INVALID_RESPONSE');}
function receipt(r:ReadReceipt,p:string,a:string){valid(r?.project_id===p&&r.asset_id===a&&UUID.test(r.read_id)&&UUID.test(r.execution_id)&&UUID.test(r.source_id)&&UUID.test(r.metadata_version_id)&&UUID.test(r.organization_id)&&Array.isArray(r.field_ids)&&r.field_ids.every(UUID.test.bind(UUID))&&r.mode==='live'&&r.capture===null&&r.representation==='raw_cells_v1'&&['COMPLETED','FAILED'].includes(r.execution_state)&&r.scope?.kind==='asset'&&r.scope.complete===(r.execution_state==='COMPLETED')&&r.counts&&Number.isInteger(r.counts.returned_rows)&&r.counts.returned_rows>=0);}
export function createReadClient(t:ReadTransport){return {
  async create(p:string,request:ReadRequest,signal?:AbortSignal){
    id(p);id(request.asset_id);id(request.metadata_version_id);request.field_ids.forEach(id);
    const r=(await t.post<ReadResult>(`/api/v1/projects/${p}/reads`,request,signal)).data;receipt(r.read,p,request.asset_id);
    valid(r.read.metadata_version_id===request.metadata_version_id&&JSON.stringify(r.read.field_ids)===JSON.stringify(request.field_ids)&&Array.isArray(r.records)&&r.records.length<=request.max_rows&&r.records.length===r.read.counts.returned_rows);
    r.records.forEach((row,index)=>{valid(row.row_number===index+1&&Array.isArray(row.values)&&row.values.length===request.field_ids.length);row.values.forEach((c,i)=>valid(c.field_id===request.field_ids[i]&&['VALUE','NULL','MISSING','PARSE_ERROR'].includes(c.state)&&(['NULL','MISSING'].includes(c.state)?c.raw_value===null:typeof c.raw_value==='string')));});
    const bytes=new TextEncoder().encode(JSON.stringify(r.records.map(row=>({row_number:row.row_number,values:row.values.map(c=>({field_id:c.field_id,state:c.state,raw_value:c.raw_value}))})))).length;
    valid(bytes===r.read.counts.serialized_bytes&&bytes<=request.max_bytes);return r;
  },
  async receipt(p:string,readId:string,asset:string,signal?:AbortSignal){const r=(await t.get<ReadReceipt>(`/api/v1/projects/${id(p)}/reads/${id(readId)}`,signal)).data;receipt(r,p,asset);return r;},
};}
export type ReadClient=ReturnType<typeof createReadClient>;
