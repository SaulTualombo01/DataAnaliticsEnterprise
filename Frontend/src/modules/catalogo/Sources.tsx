import { useState } from 'react';
import type { FormEvent } from 'react';
import type { Grant, WorkContext } from '../../platform/contracts';
import { Empty, Field, Load, Paginator, Reference, Table, useQuery, date } from '../../platform/ui';
import type { SourcesClient } from './sources-client';
import { canSource } from './sources-client';
import { CreateSource, EditSource, SourceTransition } from './SourceForms';
import { Credentials, SourceExecution } from './SourceOperations';

type Props={api:SourcesClient;context:WorkContext;grants:Grant[];expired():void;openAsset(id:string):void};
const typeNames:Record<string,string>={postgresql:'PostgreSQL',mysql:'MySQL',csv:'Archivo CSV',json:'Archivo JSON'};
const states={enabled:'Habilitada',disabled:'Deshabilitada',retired:'Retirada'};
export function SourceStatus({state}:{state:keyof typeof states}){return <span className={'status-pill source-'+state}>{states[state]}</span>;}
export function Sources({api,context,grants,expired,openAsset}:Props){
  const [page,setPage]=useState(1),[filters,setFilters]=useState({status:'',q:''}),[selected,setSelected]=useState(''),[create,setCreate]=useState(false),[notice,setNotice]=useState('');
  const read=grants.some(g=>g.permission==='m1.sources.read'&&g.scopes.some(s=>s.resource_scope!=='ASSET'));
  const writable=context.project_status==='active';
  const q=useQuery('sources:'+context.project_id+':'+page+':'+JSON.stringify(filters)+':'+read,s=>read?api.list(context.project_id,page,filters.status,filters.q,s):Promise.resolve(null),expired);
  function search(e:FormEvent<HTMLFormElement>){e.preventDefault();const f=new FormData(e.currentTarget);setFilters({status:String(f.get('status')||''),q:String(f.get('q')||'').trim()});setPage(1);setSelected('');}
  return <section className="admin-section sources-section" aria-labelledby="sources-heading">
    <div className="section-toolbar"><div><p className="eyebrow">ORÍGENES DE DATOS</p><h2 id="sources-heading">Fuentes del proyecto</h2></div><div className="row-actions"><button className="secondary" onClick={()=>{q.reload();setSelected('');setNotice('');}}>Actualizar fuentes</button>{writable&&canSource(grants,'m1.sources.create')?<button onClick={()=>setCreate(true)}>Registrar fuente</button>:null}</div></div>
    <p className="form-help">Registra el origen, configura su acceso y descubre su estructura. Habilitar una fuente no confirma su conexión.</p>
    {notice?<p className="success-note" role="status">{notice}</p>:null}
    {read?<><form className="source-filters" onSubmit={search}><Field label="Buscar fuente" name="q" type="search" maxLength={200} defaultValue={filters.q}/><label>Estado de fuente<select name="status" defaultValue={filters.status}><option value="">Todos los estados</option><option value="enabled">Habilitadas</option><option value="disabled">Deshabilitadas</option><option value="retired">Retiradas</option></select></label><button className="secondary">Aplicar filtros</button></form>
      <Load query={q.state} retry={q.reload}>{rows=>rows?<>{rows.data.length?<Table caption="Fuentes autorizadas" headings={['Fuente','Tipo','Estado','Acciones']}>{rows.data.map(s=><tr key={s.id}><th scope="row">{s.name}<Reference value={s.id}/></th><td>{typeNames[s.type]??s.type}</td><td><SourceStatus state={s.status}/></td><td><button className="secondary" aria-pressed={selected===s.id} onClick={()=>setSelected(s.id)}>Gestionar {s.name}</button></td></tr>)}</Table>:<Empty title="No hay fuentes para esta consulta">Las fuentes aparecerán según tus permisos y los filtros seleccionados.</Empty>}<Paginator info={rows.meta.page_info} change={p=>{setPage(p);setSelected('');}}/></>:null}</Load>
    </>:<Empty title="Sin lectura de fuentes">Puedes registrar una fuente si tienes esa facultad. Para consultar su detalle se requiere permiso de lectura.</Empty>}
    {create?<CreateSource api={api} project={context.project_id} expired={expired} close={()=>setCreate(false)} done={r=>{setCreate(false);setNotice('Fuente registrada y deshabilitada. Identificador: '+r.id);q.reload();if(read)setSelected(r.id);}}/>:null}
    {selected?<SourceDetail key={context.project_id+':'+selected} api={api} context={context} grants={grants} sourceId={selected} expired={expired} openAsset={openAsset} close={()=>setSelected('')} listChanged={()=>{q.reload();setNotice('');}}/>:null}
  </section>;
}
function SourceDetail({api,context,grants,sourceId,expired,openAsset,close,listChanged}:Props&{sourceId:string;close():void;listChanged():void}){
  const [epoch,setEpoch]=useState(0),[dialog,setDialog]=useState<'edit'|'activations'|'deactivations'|'retirements'|null>(null);
  const q=useQuery('source-detail:'+context.project_id+':'+sourceId+':'+epoch,s=>api.detail(context.project_id,sourceId,s),expired);
  const allow=(p:string)=>context.project_status==='active'&&canSource(grants,p,sourceId);
  const changed=()=>{setDialog(null);setEpoch(n=>n+1);listChanged();};
  return <section className="source-detail" aria-label="Detalle de la fuente"><div className="section-toolbar"><h3>Detalle y operaciones</h3><div className="row-actions"><button className="secondary" onClick={()=>{setDialog(null);setEpoch(n=>n+1);}}>Actualizar fuente</button><button className="secondary" onClick={close}>Cerrar detalle</button></div></div>
    <Load query={q.state} retry={q.reload}>{s=><div key={epoch}>
      <div className="source-summary"><div><h3>{s.name}</h3><Reference value={s.id}/></div><SourceStatus state={s.status}/></div>
      <dl className="source-facts"><div><dt>Revisión</dt><dd>{s.revision}</dd></div><div><dt>Último cambio</dt><dd>{date(s.updated_at)}</dd></div>{Object.entries(s.configuration).filter(([k])=>['host','port','database','sslmode','file_ref','encoding','delimiter','records_pointer'].includes(k)).map(([k,v])=><div key={k}><dt>{{host:'Servidor',port:'Puerto',database:'Base de datos',sslmode:'TLS',file_ref:'Archivo de origen',encoding:'Codificación',delimiter:'Delimitador',records_pointer:'Ruta de la colección'}[k]}</dt><dd>{k==='delimiter'&&v==='\t'?'Tabulación':k==='records_pointer'&&!v?'Documento completo':v}</dd></div>)}</dl>
      <div className="row-actions source-actions">{s.status!=='retired'&&allow('m1.sources.update')?<button className="secondary" onClick={()=>setDialog('edit')}>Editar fuente</button>:null}{s.status==='disabled'&&allow('m1.sources.enable')?<button onClick={()=>setDialog('activations')}>Habilitar fuente</button>:null}{s.status==='enabled'&&allow('m1.sources.disable')?<button className="secondary" onClick={()=>setDialog('deactivations')}>Deshabilitar fuente</button>:null}{s.status!=='retired'&&allow('m1.sources.retire')?<button className="secondary danger-text" onClick={()=>setDialog('retirements')}>Retirar fuente</button>:null}</div>
      {s.type==='postgresql'||s.type==='mysql'?<Credentials api={api} source={s} writable={context.project_status==='active'} grants={grants} expired={expired} changed={changed}/>:null}
      {s.type in typeNames?<SourceExecution api={api} source={s} permitted={allow('m1.discovery.execute')} testAllowed={allow('m1.sources.connection.test')} grants={grants} expired={expired} openAsset={openAsset}/>:<p>Este conector todavía no está disponible.</p>}
      {dialog==='edit'?<EditSource api={api} source={s} expired={expired} close={()=>setDialog(null)} done={changed}/>:dialog?<SourceTransition api={api} source={s} operation={dialog} expired={expired} close={()=>setDialog(null)} done={changed}/>:null}
    </div>}</Load>
  </section>;
}
