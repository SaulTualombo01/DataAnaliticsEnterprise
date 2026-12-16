import { useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { ApiError } from '../../shared/errors';
import { Dialog, ErrorNote, Field, Reason, useAction, value } from '../../platform/ui';
import type { CsvFile, Receipt, SourceDetail, SourcesClient } from './sources-client';

type Base={api:SourcesClient;expired():void;close():void};
const needsRefresh=(e:unknown)=>e instanceof ApiError&&(e.status===0||e.status===409);
export function SourceError({error}:{error:unknown}){
  const hints:Record<string,string>={CSV_STORAGE_UNAVAILABLE:'El repositorio de archivos no está disponible. Solicita al operador que revise su configuración.',CSV_QUOTA:'El proyecto alcanzó su cuota de archivos. Consulta al responsable antes de cargar otra copia.',CSV_SAMPLE_LIMIT:'El archivo supera los límites del muestreo. Revisa el ancho y la longitud de sus campos.',CSV_INVALID:'Revisa la cabecera, el delimitador, UTF-8 y el ancho de las filas de la muestra.',TARGET_NOT_ALLOWED:'El operador debe autorizar este destino antes de conectar.',CREDENTIAL_SERVICE_UNAVAILABLE:'El servicio de credenciales no está disponible. Solicita al operador que lo revise.',INSECURE_TRANSPORT:'Usa HTTPS para enviar credenciales. La excepción local debe habilitarla el operador.',SOURCE_DESTINATION_LOCKED:'El origen ya está protegido por su estado, credenciales o catálogo. Conserva el destino o registra otra fuente.'};
  return <><ErrorNote error={error}/>{error instanceof ApiError&&hints[error.code]?<p className="form-help">{hints[error.code]}</p>:null}</>;
}
type Engine='postgresql'|'mysql';
const engineName:Record<Engine,string>={postgresql:'PostgreSQL',mysql:'MySQL'};
const isEngine=(t:string):t is Engine=>t==='postgresql'||t==='mysql';
function DbFields({engine,config,change,disabled=false}:{engine:Engine;config:Record<string,string>;change(c:Record<string,string>):void;disabled?:boolean}){
  const field=(key:string,v:string)=>change({...config,[key]:v});
  return <fieldset className="form-grid" disabled={disabled}><Field label={`Servidor ${engineName[engine]}`} name="host" required maxLength={253} value={config.host} onChange={e=>field('host',e.target.value)} placeholder="db.empresa.local"/><Field label={`Puerto ${engineName[engine]}`} name="port" required inputMode="numeric" pattern="[0-9]{1,5}" value={config.port} onChange={e=>field('port',e.target.value)}/><Field label="Base de datos de origen" name="database" required maxLength={200} value={config.database} onChange={e=>field('database',e.target.value)}/><label>Protección de conexión<select name="sslmode" value={config.sslmode||'verify-full'} onChange={e=>field('sslmode',e.target.value)}><option value="verify-full">TLS con certificado y nombre verificados</option><option value="disable">Sin TLS · solo laboratorio local autorizado</option></select></label></fieldset>;
}
const initialConfig=(engine:Engine)=>({host:'',port:engine==='mysql'?'3306':'5432',database:'',sslmode:'verify-full'});
export function CreateSource({api,project,expired,close,done}:Base&{project:string;done(r:Receipt):void}){
  const [type,setType]=useState<Engine|'csv'>('postgresql'),[config,setConfig]=useState<Record<string,string>>(initialConfig('postgresql')),[file,setFile]=useState<CsvFile|null>(null),[delimiter,setDelimiter]=useState(','),[inputError,setInputError]=useState('');
  const upload=useAction(expired),action=useAction(expired),fileInput=useRef<HTMLInputElement>(null);
  const busy=upload.pending||action.pending;
  async function loadFile(){
    const selected=fileInput.current?.files?.[0];setInputError('');
    if(!selected||selected.size<1||selected.size>10485760){setInputError('Selecciona un CSV de hasta 10 MiB con cabecera.');return;}
    if(fileInput.current)fileInput.current.value='';
    void upload.run(s=>api.upload(project,selected,delimiter,s),r=>setFile(r));
  }
  function submit(e:FormEvent<HTMLFormElement>){e.preventDefault();const data=new FormData(e.currentTarget);if(type==='csv'&&!file)return;
    const c=type==='csv'?{file_ref:file!.id,encoding:'utf-8',delimiter:file!.delimiter}:config;
    void action.run(s=>api.create(project,value(data,'name'),type,c,value(data,'reason'),s),done);
  }
  return <Dialog title="Registrar fuente" close={close} locked={busy}><form onSubmit={submit} aria-busy={busy}><fieldset disabled={busy}>
    <Field label="Nombre de la fuente" name="name" required maxLength={200}/><label>Tipo de fuente<select value={type} onChange={e=>{const next=e.target.value as typeof type;setType(next);if(isEngine(next))setConfig(c=>({...c,port:initialConfig(next).port}));setFile(null);upload.clear();action.clear();}}><option value="postgresql">PostgreSQL</option><option value="mysql">MySQL</option><option value="csv">Archivo CSV</option></select></label>
    {isEngine(type)?<><p className="form-help">Configura el destino. Las credenciales se ingresan por separado después del registro.</p><DbFields engine={type} config={config} change={setConfig}/></>:<div className="csv-upload"><p>Se conservará una copia del archivo como origen del catálogo. UTF-8, cabecera obligatoria, hasta 10 MiB.</p>{file?<p className="success-note" role="status">Archivo cargado: {file.column_count} columnas; {file.sampled_rows} filas analizadas. {file.sample_complete?'La inferencia cubrió todas las filas.':'La inferencia usa una muestra de hasta 1.000 filas.'}<small className="identifier">Referencia: {file.id}</small></p>:<><label>Delimitador CSV<select value={delimiter} onChange={e=>setDelimiter(e.target.value)}><option value=",">Coma (,)</option><option value=";">Punto y coma (;)</option><option value={'\t'}>Tabulación</option><option value="|">Barra vertical (|)</option></select></label>
    </>}{!file?<><label htmlFor="csv-source-file">Archivo CSV<input id="csv-source-file" ref={fileInput} type="file" accept=".csv,text/csv"/></label><button type="button" className="secondary" onClick={()=>void loadFile()}>Cargar archivo</button></>:null}
    {inputError?<p className="error-text" role="alert">{inputError}</p>:null}{upload.error?<SourceError error={upload.error}/>:null}{upload.error instanceof ApiError&&upload.error.status===0?<p className="warning-note">No se confirmó la carga. Consulta su estado con el operador antes de crear otra copia.</p>:null}
    <p className="form-help">El análisis conserva metadatos; no mide la calidad ni muestra celdas. Cargar un archivo no registra aún la fuente. Cancelar el registro conserva el archivo ya cargado y su referencia.</p></div>}
    <Reason/></fieldset>{action.error?<SourceError error={action.error}/>:null}{busy?<p role="status">{upload.pending?'Cargando y analizando el archivo…':'Registrando la fuente…'}</p>:null}
    <div className="form-actions"><button type="button" className="secondary" disabled={busy} onClick={close}>Cancelar</button><button disabled={busy||(type==='csv'&&!file)||needsRefresh(action.error)}>{action.pending?'Registrando…':'Registrar fuente'}</button></div></form></Dialog>;
}
export function EditSource({api,source,expired,close,done}:Base&{source:SourceDetail;done():void}){
  const [base,setBase]=useState(source),[config,setConfig]=useState(source.configuration),[refreshed,setRefreshed]=useState(false);
  const action=useAction(expired),refresh=useAction(expired);const busy=action.pending||refresh.pending;
  const reload=()=>void refresh.run(s=>api.detail(source.project_id,source.id,s),r=>{setBase(r);setConfig(r.configuration);setRefreshed(true);action.clear();});
  function submit(e:FormEvent<HTMLFormElement>){e.preventDefault();const data=new FormData(e.currentTarget);void action.run(s=>api.edit(base.project_id,base.id,value(data,'name'),config,base.revision,value(data,'reason'),s),done);}
  return <Dialog title="Editar fuente" close={close} locked={busy}><form onSubmit={submit} aria-busy={busy}><fieldset disabled={busy}><Field label="Nombre de la fuente" name="name" defaultValue={source.name} required maxLength={200}/>{isEngine(base.type)?<><DbFields engine={base.type} config={config} change={setConfig} disabled={base.status!=='disabled'}/><p className="form-help">El destino solo cambia estando deshabilitada y sin credenciales, activos o descubrimientos vinculados.</p></>:<p>El archivo de origen se conserva. Para catalogar otro archivo, registra otra fuente.</p>}<Reason/></fieldset>{action.error?<SourceError error={action.error}/>:null}{needsRefresh(action.error)?<button type="button" className="secondary" disabled={busy} onClick={reload}>Actualizar referencia de fuente</button>:null}{refresh.error?<SourceError error={refresh.error}/>:null}{refreshed?<p role="status">Referencia actualizada. Se conservan nombre y motivo propuestos; revisa el destino actual antes de confirmar.</p>:null}<div className="form-actions"><button type="button" className="secondary" disabled={busy} onClick={close}>Cancelar</button><button disabled={busy||needsRefresh(action.error)||base.status==='retired'}>Guardar fuente</button></div></form></Dialog>;
}
export function SourceTransition({api,source,operation,expired,close,done}:Base&{source:SourceDetail;operation:'activations'|'deactivations'|'retirements';done():void}){
  const label={activations:'Habilitar fuente',deactivations:'Deshabilitar fuente',retirements:'Retirar fuente'}[operation];
  const action=useAction(expired);
  function submit(e:FormEvent<HTMLFormElement>){e.preventDefault();const data=new FormData(e.currentTarget);void action.run(s=>api.state(source.project_id,source.id,operation,source.revision,value(data,'reason'),s),done);}
  return <Dialog title={label} close={close} locked={action.pending}><form onSubmit={submit}><p>{source.name}. {operation==='retirements'?'El retiro es definitivo y conserva catálogo, archivos e historial.':operation==='activations'?'Habilitar no confirma que el origen esté disponible.':'Se detienen las nuevas operaciones sobre el origen; se conserva el catálogo.'}</p><fieldset disabled={action.pending}><Reason/></fieldset>{action.error?<SourceError error={action.error}/>:null}{needsRefresh(action.error)?<p className="form-help">Cierra este formulario y actualiza la fuente antes de volver a confirmar.</p>:null}<div className="form-actions"><button type="button" className="secondary" disabled={action.pending} onClick={close}>Cancelar</button><button className={operation==='retirements'?'danger':undefined} disabled={action.pending||needsRefresh(action.error)}>{label}</button></div></form></Dialog>;
}
