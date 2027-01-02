import { useRef, useState } from 'react';
import type { FormEvent } from 'react';
import type { Grant } from '../../platform/contracts';
import { ApiError } from '../../shared/errors';
import { Dialog, Field, Load, Reason, useAction, useQuery, value } from '../../platform/ui';
import { canSource } from './sources-client';
import type { ConnectionResult, CredentialState, CsvDiscovery, DiscoveryOutcome, JsonDiscovery, PgDiscovery, SourceDetail, SourcesClient } from './sources-client';
import { SourceError } from './SourceForms';

type Props={api:SourcesClient;source:SourceDetail;expired():void};
const refreshNeeded=(e:unknown)=>e instanceof ApiError&&(e.status===0||e.status===409);
const credentialLabels={active:'Disponibles',disabled:'Deshabilitadas',retired:'Retiradas',needs_configuration:'Sin configurar'};
const outcomeLabels:Record<DiscoveryOutcome,string>={CREATED:'Nueva',CHANGED:'Actualizada (nueva versión)',UNCHANGED:'Sin cambios'};
function discoverySummary(tables:{outcome:DiscoveryOutcome}[]){
  const count=(o:DiscoveryOutcome)=>tables.filter(t=>t.outcome===o).length;
  return `${tables.length} tablas: ${count('CREATED')} nuevas, ${count('CHANGED')} actualizadas y ${count('UNCHANGED')} sin cambios. Las descripciones y sinónimos se conservan.`;
}
export function Credentials({api,source,writable,grants,expired,changed}:Props&{writable:boolean;grants:Grant[];changed():void}){
  const [dialog,setDialog]=useState<'save'|'deactivations'|'retirements'|null>(null);
  const q=useQuery('credential:'+source.project_id+':'+source.id+':'+source.revision,s=>api.credentials(source.project_id,source.id,s),expired);
  const write=writable&&canSource(grants,'m1.sources.credentials.write',source.id);
  return <section className="source-card" aria-labelledby="credential-heading"><h4 id="credential-heading">Credenciales de acceso</h4><p className="form-help">La plataforma conserva el acceso cifrado. No devuelve ni muestra las credenciales guardadas.</p>
    <Load query={q.state} retry={q.reload}>{c=><><p><strong>{credentialLabels[c.status]}</strong></p><div className="row-actions">
      {write&&source.status!=='retired'?<button className="secondary" onClick={()=>setDialog('save')}>{c.configured?'Reemplazar credenciales':'Configurar credenciales'}</button>:null}
      {write&&c.status==='active'?<button className="secondary" onClick={()=>setDialog('deactivations')}>Deshabilitar credenciales</button>:null}
      {write&&(c.status==='active'||c.status==='disabled')?<button className="secondary danger-text" onClick={()=>setDialog('retirements')}>Retirar credenciales</button>:null}</div>
      {dialog==='save'?<CredentialForm api={api} source={source} credential={c} expired={expired} close={()=>setDialog(null)} done={changed}/>:dialog?<CredentialTransition api={api} source={source} credential={c} operation={dialog} expired={expired} close={()=>setDialog(null)} done={changed}/>:null}
    </>}</Load>
  </section>;
}
export function CredentialForm({api,source,credential,expired,close,done}:Props&{credential:CredentialState;close():void;done():void}){
  const [base,setBase]=useState(credential),[updated,setUpdated]=useState(false);
  const form=useRef<HTMLFormElement>(null),action=useAction(expired),refresh=useAction(expired);
  const busy=action.pending||refresh.pending;
  const local=['localhost','127.0.0.1','[::1]'].includes(window.location.hostname),transport=window.location.protocol==='https:'||local;
  function clearMaterial(){for(const name of ['username','password']){const input=form.current?.elements.namedItem(name);if(input instanceof HTMLInputElement)input.value='';}}
  function submit(e:FormEvent<HTMLFormElement>){
    e.preventDefault();const data=new FormData(e.currentTarget),username=String(data.get('username')||''),password=String(data.get('password')||''),reason=value(data,'reason');
    clearMaterial();data.delete('username');data.delete('password');
    void action.run(s=>api.saveCredentials(source.project_id,source.id,base.source_revision,base.status==='retired'?null:base.credential_revision,username,password,reason,s),done);
  }
  return <Dialog title="Configurar credenciales" close={()=>{clearMaterial();close();}} locked={busy}><form ref={form} onSubmit={submit} aria-busy={busy} autoComplete="off">
    <p>Ingresa material completo para <strong>{source.name}</strong>. Nunca se recupera la contraseña anterior.</p>
    {!transport?<p className="warning-note">Abre la plataforma mediante HTTPS antes de ingresar credenciales.</p>:local&&window.location.protocol!=='https:'?<p className="form-help">Estás en HTTP local. El operador debe habilitar la excepción de laboratorio; para desplegar, usa HTTPS.</p>:null}
    <fieldset disabled={busy||!transport}><Field label="Usuario del origen" name="username" autoComplete="off" required maxLength={256}/><Field label="Contraseña del origen" name="password" type="password" autoComplete="new-password" required maxLength={4096}/><Reason/></fieldset>
    <p className="form-help">El usuario y la contraseña se vacían al enviar, cerrar o cambiar de contexto, incluso si la operación falla.</p>
    {action.error?<SourceError error={action.error}/>:null}{refreshNeeded(action.error)?<button className="secondary" type="button" disabled={busy} onClick={()=>{clearMaterial();void refresh.run(s=>api.credentials(source.project_id,source.id,s),c=>{setBase(c);setUpdated(true);action.clear();});}}>Actualizar referencias de credenciales</button>:null}
    {refresh.error?<SourceError error={refresh.error}/>:null}{updated?<p role="status">Referencias actualizadas. Ingresa nuevamente las credenciales y revisa el motivo antes de confirmar.</p>:null}
    <div className="form-actions"><button type="button" className="secondary" disabled={busy} onClick={()=>{clearMaterial();close();}}>Cancelar</button><button disabled={busy||!transport||refreshNeeded(action.error)}>{action.pending?'Guardando…':'Guardar credenciales'}</button></div>
  </form></Dialog>;
}
function CredentialTransition({api,source,credential,operation,expired,close,done}:Props&{credential:CredentialState;operation:'deactivations'|'retirements';close():void;done():void}){
  const action=useAction(expired),label=operation==='retirements'?'Retirar credenciales':'Deshabilitar credenciales';
  function submit(e:FormEvent<HTMLFormElement>){e.preventDefault();const data=new FormData(e.currentTarget);if(credential.credential_revision===null)return;void action.run(s=>api.credentialState(source.project_id,source.id,operation,credential.source_revision,credential.credential_revision!,value(data,'reason'),s),done);}
  return <Dialog title={label} close={close} locked={action.pending}><form onSubmit={submit}><p>{operation==='retirements'?'El retiro elimina el material cifrado y conserva el historial. Para volver a conectar debes ingresar material nuevo.':'Se bloquea el uso de las credenciales. Reactivarlas requiere reemplazo explícito.'}</p><fieldset disabled={action.pending}><Reason/></fieldset>{action.error?<SourceError error={action.error}/>:null}{refreshNeeded(action.error)?<p>Actualiza la fuente antes de volver a confirmar.</p>:null}<div className="form-actions"><button type="button" className="secondary" disabled={action.pending} onClick={close}>Cancelar</button><button className={operation==='retirements'?'danger':undefined} disabled={action.pending||refreshNeeded(action.error)}>{label}</button></div></form></Dialog>;
}
const connectionMessages={success:'Conexión verificada.',authentication_failed:'El origen rechazó las credenciales. Revisa y reemplaza el acceso.',origin_unavailable:'El origen no está disponible. Revisa el servidor y la red.',timeout:'La prueba agotó su tiempo. Revisa la disponibilidad del origen.'};
export function SourceExecution({api,source,permitted,testAllowed,grants,expired,openAsset}:Props&{permitted:boolean;testAllowed:boolean;grants:Grant[];openAsset(id:string):void}){
  const [test,setTest]=useState<ConnectionResult|null>(null),[result,setResult]=useState<CsvDiscovery|JsonDiscovery|PgDiscovery|null>(null),[invalid,setInvalid]=useState('');
  const action=useAction(expired),probe=useAction(expired);
  const enabled=source.status==='enabled',canOperate=enabled&&!action.pending&&!probe.pending;
  function discover(e:FormEvent<HTMLFormElement>){e.preventDefault();setInvalid('');setResult(null);const f=new FormData(e.currentTarget);
    const schemas=String(f.get('schemas')||'').split(',').map(v=>v.trim());
    if(source.type==='postgresql'&&(schemas.length>10||schemas.some(s=>!s||s.length>500||s.startsWith('pg_')||s==='information_schema')||new Set(schemas).size!==schemas.length)){setInvalid('Escribe entre 1 y 10 esquemas distintos, separados por comas, sin esquemas de sistema.');return;}
    void action.run<CsvDiscovery|JsonDiscovery|PgDiscovery>(s=>source.type==='json'?api.json(source.project_id,source.id,source.revision,s):source.type==='csv'?api.csv(source.project_id,source.id,source.revision,s):source.type==='mysql'?api.mysql(source.project_id,source.id,source.revision,s):api.postgres(source.project_id,source.id,source.revision,schemas,s),setResult);
  }
  const canOpen=(asset:string)=>['m1.assets.read','m1.dictionary.read'].every(p=>grants.some(g=>g.permission===p&&g.scopes.some(s=>s.resource_scope==='PROJECT'||s.resource_scope==='SOURCE'&&s.resource_id===source.id||s.resource_scope==='ASSET'&&s.resource_id===asset)));
  const assets=result?('asset_id' in result?[{asset_id:result.asset_id,name:source.name}]:result.tables):[];
  return <section className="source-card"><h4>Conexión y catálogo</h4>{!enabled?<p className="form-help">La fuente debe estar habilitada para realizar nuevas pruebas o descubrimientos.</p>:null}
    {(source.type==='postgresql'||source.type==='mysql')&&testAllowed?<><button className="secondary" disabled={!canOperate||refreshNeeded(probe.error)} onClick={()=>{setTest(null);void probe.run(s=>api.test(source.project_id,source.id,source.revision,s),setTest);}}>Probar conexión</button>{probe.pending?<p role="status">Verificando conexión…</p>:null}{probe.error?<SourceError error={probe.error}/>:null}{test?<p role="status" className={test.code==='success'?'success-note':'warning-note'}>{connectionMessages[test.code]} <small>{test.duration_ms} ms. Esta prueba no evalúa calidad ni acceso a todas las tablas.</small></p>:null}</>:null}
    {permitted?<form className="discovery-form" onSubmit={discover}>{source.type==='postgresql'?<Field label="Esquemas a descubrir" name="schemas" defaultValue="public" required maxLength={5009} hint="Separa hasta 10 esquemas con comas. Se consultan metadatos; no filas empresariales."/>:source.type==='mysql'?<p className="form-help">Se descubre la base configurada en la fuente. Solo aparecen las tablas que la cuenta puede ver; se consultan metadatos, no filas empresariales.</p>:source.type==='json'?<p className="form-help">Se infieren rutas y tipos de hasta 1.000 registros, con objetos y arreglos anidados; no se guardan valores.</p>:<p className="form-help">Se infieren campos de la cabecera y hasta 1.000 filas; no se calculan métricas de calidad.</p>}<button disabled={!canOperate||refreshNeeded(action.error)}>{action.pending?'Descubriendo…':'Descubrir metadatos'}</button></form>:null}
    {action.pending?<p role="status">Leyendo la estructura y preparando el catálogo…</p>:null}{invalid?<p role="alert" className="error-text">{invalid}</p>:null}{action.error?<SourceError error={action.error}/>:null}{refreshNeeded(action.error)||refreshNeeded(probe.error)?<p className="form-help">Actualiza la fuente antes de realizar otra operación. No se reenvían solicitudes automáticamente.</p>:null}
    {result?<div className="discovery-result" role="status"><h4>Metadatos disponibles</h4>{'sampled_rows' in result?<p>{result.field_count} campos; {result.sampled_rows} filas analizadas. {result.sample_complete?'La inferencia cubrió todas las filas.':'Inferencia por muestra: los tipos no certifican las filas restantes.'} {result.outcome==='unchanged'?'El activo conserva su versión.':''}</p>:'sampled_records' in result?<p>{result.field_count} campos; {result.sampled_records} registros analizados. {result.sample_complete?'La inferencia cubrió todos los registros.':'Inferencia por muestra: los tipos no certifican los registros restantes.'} {result.outcome==='unchanged'?'El activo conserva su versión.':''}</p>:<p>{discoverySummary(result.tables)}</p>}{assets.length?<ul>{assets.map(a=><li key={a.asset_id}>{a.name} {'outcome' in a?<small className="status-note">{outcomeLabels[a.outcome]}</small>:null} {canOpen(a.asset_id)?<button className="link-button" onClick={()=>openAsset(a.asset_id)}>Abrir diccionario de {a.name}</button>:<small className="identifier">Activo: {a.asset_id}</small>}</li>)}</ul>:<p>No se encontraron tablas en el alcance.</p>}{'missing_tables' in result&&result.missing_tables.length?<><p className="warning-note">Ya no aparecen en el origen; quedan marcadas como ausentes, sin borrarse:</p><ul>{result.missing_tables.map(m=><li key={m.asset_id}>{m.namespace}.{m.name}</li>)}</ul></>:null}</div>:null}
  </section>;
}
