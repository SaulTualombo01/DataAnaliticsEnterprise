import { useState } from 'react';
import type { ContentGrant, Member } from './contracts';
import type { AdminProps } from './AdminLists';
import { Dialog, Empty, Field, Load, MutationDialog, Paginator, Reference, Status, Table, value, useQuery } from './ui';
import { ApiError, UUID } from '../shared/errors';

export const contentPermissionNames:Record<string,string>={'tc13.reads.create':'Crear lecturas','tc13.content.read':'Recibir contenido','tc13.reads.receipts.read':'Consultar recibos sin filas'};
export function ContentGrants({api,org,project,member,permissions,activeProject,expired,notify,close}:AdminProps&{org:string;project:string;member:Member;permissions:string[];activeProject:boolean;close():void}){
  const [page,setPage]=useState(1),[epoch,setEpoch]=useState(0),[create,setCreate]=useState(false),[target,setTarget]=useState<ContentGrant>();
  const q=useQuery('content-grants:'+org+':'+project+':'+member.current_assignment_id+':'+page+':'+epoch,s=>api.contentGrants(org,project,member.current_assignment_id!,page,s),expired);
  const changed=()=>setEpoch(n=>n+1);
  return <Dialog title="Acceso explícito a contenido" close={close}><p>Ver metadatos no permite leer filas. Cada concesión se limita a una fuente o activo dentro del alcance funcional del empleado.</p><p className="form-help">Se requiere crear lecturas y recibir contenido para iniciar una lectura. Consultar recibos no entrega filas. Cambiar o revocar el rol impide reutilizar estas concesiones.</p>
    <div className="row-actions">{activeProject&&member.status==='active'&&permissions.includes('tc.company.roles.assign')?<button onClick={()=>setCreate(true)}>Conceder acceso a contenido</button>:null}<button className="secondary" onClick={q.reload}>Actualizar concesiones</button></div>
    <Load query={q.state} retry={q.reload}>{r=><>{r.data.length?<Table caption="Concesiones de contenido" headings={['Permiso y recurso','Estado','Acciones']}>{r.data.map(g=><tr key={g.id}><th scope="row">{contentPermissionNames[g.permission_code]||g.permission_code}<small className="cell-detail">{g.resource_scope==='SOURCE'?'Fuente':'Activo'}</small><Reference value={g.resource_id}/></th><td><Status value={g.status}/></td><td>{g.status==='active'&&permissions.includes('tc.company.roles.revoke')?<button className="secondary danger-text" onClick={()=>setTarget(g)}>Revocar concesión</button>:null}</td></tr>)}</Table>:<Empty title="Sin concesiones de contenido">El rol funcional mantiene sus permisos de metadatos. No se concede acceso a filas automáticamente.</Empty>}<Paginator info={r.meta.page_info} change={setPage}/></>}</Load>
    <div className="form-actions"><button className="secondary" onClick={close}>Cerrar concesiones</button></div>
    {create?<MutationDialog title="Conceder acceso a contenido" label="Confirmar concesiones" expired={expired} close={()=>setCreate(false)} description="Selecciona capacidades explícitas. La concesión queda vinculada a esta asignación de rol; no se recupera tras sustituirla."
      submit={(d,s)=>{const selected=d.getAll('permissions').map(String);if(!selected.length)throw new ApiError(422);return api.grantContent(org,project,member.current_assignment_id!,value(d,'scope') as 'SOURCE'|'ASSET',value(d,'resource'),selected,value(d,'reason'),s);}} done={()=>{setCreate(false);changed();notify('Concesiones de contenido registradas. El empleado debe actualizar sus accesos.');}}>
      <label>Tipo de recurso de contenido<select name="scope" defaultValue="ASSET"><option value="ASSET">Un activo</option><option value="SOURCE">Una fuente</option></select></label><Field label="Identificador del recurso de contenido" name="resource" pattern={UUID.source} required/>
      <fieldset className="scope-editor"><legend>Capacidades a conceder</legend>{Object.entries(contentPermissionNames).map(([code,name])=><label className="choice" key={code}><input type="checkbox" name="permissions" value={code}/>{name}</label>)}</fieldset>
    </MutationDialog>:null}
    {target?<MutationDialog title="Revocar concesión de contenido" label="Confirmar revocación" danger expired={expired} close={()=>setTarget(undefined)} submit={(d,s)=>api.revokeContent(org,project,target.id,value(d,'reason'),s)} done={()=>{setTarget(undefined);changed();notify('Concesión de contenido revocada.');}}><p>{contentPermissionNames[target.permission_code]}</p><Reference value={target.resource_id}/></MutationDialog>:null}
  </Dialog>;
}
