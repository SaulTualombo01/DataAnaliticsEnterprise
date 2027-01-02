import { ApiError, UUID } from '../../shared/errors';
import type { Envelope } from '../../shared/contracts';
import type { Page, Grant } from '../../platform/contracts';

export type SourceState='enabled'|'disabled'|'retired';
export type Source={id:string;organization_id:string;project_id:string;name:string;type:string;status:SourceState;revision:number;created_at:string;updated_at:string};
export type SourceDetail=Source&{configuration:Record<string,string>};
export type Receipt={id:string;project_id:string;status:SourceState;revision:number;updated_at:string};
export type CredentialState={source_id:string;project_id:string;source_revision:number;credential_revision:number|null;status:'active'|'disabled'|'retired'|'needs_configuration';configured:boolean};
export type ConnectionResult={source_id:string;project_id:string;source_revision:number;code:'success'|'authentication_failed'|'origin_unavailable'|'timeout';duration_ms:number;checked_at:string};
export type CsvFile={id:string;project_id:string;size_bytes:number;sha256:string;encoding:'utf-8';delimiter:string;column_count:number;sampled_rows:number;sample_complete:boolean;created_at:string};
export type CsvDiscovery={project_id:string;source_id:string;source_revision:number;execution_id:string;asset_id:string;metadata_version_id:string;outcome:'created'|'unchanged';field_count:number;sampled_rows:number;sample_complete:boolean;completed_at:string};
export type JsonFile={id:string;project_id:string;size_bytes:number;sha256:string;encoding:'utf-8';records_pointer:string;field_count:number;sampled_records:number;sample_complete:boolean;created_at:string};
export type JsonDiscovery={project_id:string;source_id:string;source_revision:number;execution_id:string;asset_id:string;metadata_version_id:string;outcome:'created'|'unchanged';field_count:number;sampled_records:number;sample_complete:boolean;completed_at:string};
export type DiscoveryOutcome='CREATED'|'CHANGED'|'UNCHANGED';
export type PgDiscovery={project_id:string;source_id:string;request_id:string;completed_at:string;execution_id:string;tables:{asset_id:string;metadata_version_id:string;namespace:string;name:string;column_count:number;constraint_count:number;outcome:DiscoveryOutcome}[];missing_tables:{asset_id:string;metadata_version_id:string;namespace:string;name:string}[]};
export type SourceTransport={get<T>(path:string,signal?:AbortSignal):Promise<Envelope<T>>;write<T>(method:'POST'|'PUT',path:string,body:unknown,signal?:AbortSignal):Promise<Envelope<T>>;upload<T>(path:string,file:File,contentType:string,signal?:AbortSignal):Promise<Envelope<T>>};
function valid(test:unknown):asserts test{if(!test)throw new ApiError(502,'INVALID_RESPONSE');}
function id(value:string){if(!UUID.test(value))throw new ApiError(422,'INVALID_IDENTIFIER');return value;}
const base=(p:string)=>`/api/v1/projects/${id(p)}/sources`;
const path=(p:string,s:string)=>base(p)+'/'+id(s);
const revision=(n:number)=>Number.isSafeInteger(n)&&n>=0;
function tables(r:PgDiscovery,p:string,s:string){valid(r?.project_id===p&&r.source_id===s&&UUID.test(r.request_id)&&Array.isArray(r.tables)&&r.tables.length<=50);valid(UUID.test(r.execution_id)&&Array.isArray(r.missing_tables));r.tables.forEach(a=>valid(UUID.test(a.asset_id)&&UUID.test(a.metadata_version_id)&&typeof a.name==='string'&&typeof a.namespace==='string'&&['CREATED','CHANGED','UNCHANGED'].includes(a.outcome)));r.missing_tables.forEach(a=>valid(UUID.test(a.asset_id)&&typeof a.name==='string'));return r;}
function source(s:Source,p:string){valid(s?.project_id===p&&UUID.test(s.id)&&UUID.test(s.organization_id)&&typeof s.name==='string'&&typeof s.type==='string'&&['enabled','disabled','retired'].includes(s.status)&&revision(s.revision));}
function receipt(s:Receipt,p:string,sid?:string){valid(s?.project_id===p&&UUID.test(s.id)&&(!sid||s.id===sid)&&['enabled','disabled','retired'].includes(s.status)&&revision(s.revision));}
function credentials(s:CredentialState,p:string,sid:string){valid(s?.project_id===p&&s.source_id===sid&&revision(s.source_revision)&&(s.credential_revision===null||revision(s.credential_revision))&&['active','disabled','retired','needs_configuration'].includes(s.status)&&typeof s.configured==='boolean');}
export function canSource(grants:Grant[],permission:string,sourceId?:string){return grants.some(g=>g.permission===permission&&g.scopes.some(s=>s.resource_scope==='PROJECT'||(sourceId&&s.resource_scope==='SOURCE'&&s.resource_id===sourceId)));}
export function createSourcesClient(t:SourceTransport){
  const api={
    async list(p:string,page:number,status:string,q:string,signal?:AbortSignal):Promise<Page<Source>>{
      if(!Number.isSafeInteger(page)||page<1)throw new ApiError(422);
      const query=new URLSearchParams({page:String(page),page_size:'25'});if(status)query.set('status',status);if(q)query.set('q',q);
      const r=await t.get<Source[]>(base(p)+'?'+query,signal) as Page<Source>;
      valid(Array.isArray(r.data)&&r.data.length<=25&&r.meta.page_info?.page===page&&r.meta.page_info.page_size===25&&r.meta.page_info.returned_count===r.data.length&&typeof r.meta.page_info.has_next==='boolean');
      r.data.forEach(s=>source(s,p));return r;
    },
    async detail(p:string,s:string,signal?:AbortSignal){const r=(await t.get<SourceDetail>(path(p,s),signal)).data;source(r,p);valid(r.id===s&&r.configuration&&typeof r.configuration==='object'&&!Array.isArray(r.configuration)&&Object.values(r.configuration).every(v=>typeof v==='string'));return r;},
    async create(p:string,name:string,type:'postgresql'|'mysql'|'csv'|'json',configuration:Record<string,string>,reason:string,signal?:AbortSignal){const r=(await t.write<Receipt>('POST',base(p),{name,type,configuration,reason},signal)).data;receipt(r,p);return r;},
    async edit(p:string,s:string,name:string,configuration:Record<string,string>,expected_revision:number,reason:string,signal?:AbortSignal){const r=(await t.write<Receipt>('PUT',path(p,s),{name,configuration,expected_revision,reason},signal)).data;receipt(r,p,s);return r;},
    async state(p:string,s:string,op:'activations'|'deactivations'|'retirements',expected_revision:number,reason:string,signal?:AbortSignal){const r=(await t.write<Receipt>('POST',path(p,s)+'/'+op,{expected_revision,reason},signal)).data;receipt(r,p,s);return r;},
    async credentials(p:string,s:string,signal?:AbortSignal){const r=(await t.get<CredentialState>(path(p,s)+'/credentials',signal)).data;credentials(r,p,s);return r;},
    async saveCredentials(p:string,s:string,expected_revision:number,expected_credential_revision:number|null,username:string,password:string,reason:string,signal?:AbortSignal){const r=(await t.write<CredentialState>('PUT',path(p,s)+'/credentials',{expected_revision,expected_credential_revision,username,password,reason},signal)).data;credentials(r,p,s);return r;},
    async credentialState(p:string,s:string,op:'deactivations'|'retirements',expected_revision:number,expected_credential_revision:number,reason:string,signal?:AbortSignal){const r=(await t.write<CredentialState>('POST',path(p,s)+'/credentials/'+op,{expected_revision,expected_credential_revision,reason},signal)).data;credentials(r,p,s);return r;},
    async test(p:string,s:string,expected_revision:number,signal?:AbortSignal){const r=(await t.write<ConnectionResult>('POST',path(p,s)+'/connection-tests',{expected_revision},signal)).data;valid(r?.project_id===p&&r.source_id===s&&r.source_revision===expected_revision&&['success','authentication_failed','origin_unavailable','timeout'].includes(r.code)&&typeof r.duration_ms==='number');return r;},
    async upload(p:string,file:File,delimiter:string,signal?:AbortSignal){
      if(!file.size||file.size>10485760)throw new ApiError(413,'CSV_TOO_LARGE');
      const r=(await t.upload<CsvFile>(`/api/v1/projects/${id(p)}/csv-files?`+new URLSearchParams({delimiter}),file,'text/csv; charset=utf-8',signal)).data;
      valid(r?.project_id===p&&UUID.test(r.id)&&r.size_bytes===file.size&&r.encoding==='utf-8'&&r.delimiter===delimiter&&/^[0-9a-f]{64}$/.test(r.sha256)&&typeof r.sample_complete==='boolean'&&Number.isInteger(r.sampled_rows)&&r.sampled_rows>=0&&r.sampled_rows<=1000);return r;
    },
    async uploadJson(p:string,file:File,records_pointer:string,signal?:AbortSignal){
      if(!file.size||file.size>10485760)throw new ApiError(413,'JSON_TOO_LARGE');
      const r=(await t.upload<JsonFile>(`/api/v1/projects/${id(p)}/json-files?`+new URLSearchParams({records_pointer}),file,'application/json; charset=utf-8',signal)).data;
      valid(r?.project_id===p&&UUID.test(r.id)&&r.size_bytes===file.size&&r.encoding==='utf-8'&&r.records_pointer===records_pointer&&/^[0-9a-f]{64}$/.test(r.sha256)&&typeof r.sample_complete==='boolean'&&Number.isInteger(r.field_count)&&r.field_count>=1&&Number.isInteger(r.sampled_records)&&r.sampled_records>=1&&r.sampled_records<=1000);return r;
    },
    async json(p:string,s:string,expected_revision:number,signal?:AbortSignal){const r=(await t.write<JsonDiscovery>('POST',path(p,s)+'/json-discoveries',{expected_revision},signal)).data;valid(r?.project_id===p&&r.source_id===s&&r.source_revision===expected_revision&&UUID.test(r.asset_id)&&UUID.test(r.metadata_version_id)&&UUID.test(r.execution_id)&&['created','unchanged'].includes(r.outcome)&&Number.isInteger(r.sampled_records)&&typeof r.sample_complete==='boolean');return r;},
    async csv(p:string,s:string,expected_revision:number,signal?:AbortSignal){const r=(await t.write<CsvDiscovery>('POST',path(p,s)+'/csv-discoveries',{expected_revision},signal)).data;valid(r?.project_id===p&&r.source_id===s&&r.source_revision===expected_revision&&UUID.test(r.asset_id)&&UUID.test(r.metadata_version_id)&&UUID.test(r.execution_id)&&['created','unchanged'].includes(r.outcome)&&typeof r.sample_complete==='boolean');return r;},
    async postgres(p:string,s:string,expected_revision:number,schemas:string[],signal?:AbortSignal){const r=(await t.write<PgDiscovery>('POST',path(p,s)+'/postgres-discoveries',{expected_revision,schemas},signal)).data;return tables(r,p,s);},
    async mysql(p:string,s:string,expected_revision:number,signal?:AbortSignal){const r=(await t.write<PgDiscovery>('POST',path(p,s)+'/mysql-discoveries',{expected_revision},signal)).data;return tables(r,p,s);},
  };return api;
}
export type SourcesClient=ReturnType<typeof createSourcesClient>;
