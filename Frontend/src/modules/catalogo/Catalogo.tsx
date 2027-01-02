import { useEffect, useRef, useState } from 'react';
import type { Asset, FieldPage, Gateway } from '../../shared/contracts';
import { aborted, ApiError, message } from '../../shared/http';
import type { Grant } from '../../platform/contracts';
import { ReadCsv } from '../lecturas/ReadCsv';
import { dateLabel, inferred, keyLabel, locationLabel, nullableLabel, sourceLabel, statusLabel, typeLabel } from './dictionary';

type State = { phase: 'loading' } | { phase: 'ready'; asset: Asset; fields: FieldPage } | { phase: 'error'; error: unknown };
export function Catalogo({ gateway, projectId, assetId, onExpired,grants=[],archived=false }: { gateway: Gateway; projectId: string; assetId: string; onExpired(): void;grants?:Grant[];archived?:boolean }) {
  const [state, setState] = useState<State>({ phase: 'loading' });
  const [page, setPage] = useState(1);
  const [attempt, setAttempt] = useState(0);
  const snapshot = useRef<Asset | null>(null);
  useEffect(() => {
    const controller = new AbortController();
    async function load() {
      try {
        const current = await gateway.asset(projectId, assetId, controller.signal);
        if (controller.signal.aborted) return;
        // Revalidate access but retain the initial metadata version across pages.
        const asset = snapshot.current ?? current;
        snapshot.current = asset;
        const fields = await gateway.fields(projectId, assetId, asset.metadata_version_id, page, controller.signal);
        if (!controller.signal.aborted) setState({ phase: 'ready', asset, fields });
      } catch (error) {
        if (controller.signal.aborted || aborted(error)) return;
        if (error instanceof ApiError && error.status === 401) { onExpired(); return; }
        setState({ phase: 'error', error });
      }
    }
    void load();
    return () => controller.abort();
  }, [gateway, projectId, assetId, page, attempt, onExpired]);

  if (state.phase === 'loading') return <div className="notice" role="status"><span className="spinner" aria-hidden="true" /><h2>Cargando el activo</h2><p>Consultando su estructura y diccionario.</p></div>;
  if (state.phase === 'error') return <div className="notice error" role="alert"><h2>No se pudo abrir el diccionario</h2><p>{message(state.error)}</p>{state.error instanceof ApiError && state.error.requestId ? <p className="reference">Referencia: {state.error.requestId}</p> : null}<button onClick={() => { setState({ phase: 'loading' }); setAttempt(n => n + 1); }}>Volver a intentar</button></div>;
  const { asset, fields } = state;
  const permit=(p:string)=>grants.some(g=>g.permission===p&&g.scopes.some(s=>s.resource_scope==='PROJECT'||s.resource_scope==='SOURCE'&&s.resource_id===asset.source_id||s.resource_scope==='ASSET'&&s.resource_id===assetId));
  const go = (next: number) => { setState({ phase: 'loading' }); setPage(next); };
  return <article className="asset">
    <div className="asset-heading"><div><p className="path">{locationLabel(asset)}</p><h2>{asset.name}</h2><p>{asset.business_description || 'Este activo aún no tiene una descripción de negocio.'}</p>{asset.synonyms.length ? <p className="field-path">También conocido como: {asset.synonyms.join(', ')}</p> : null}</div><span className="status-pill" data-status={asset.status}>{statusLabel(asset)}</span></div>
    <dl className="asset-context ink-card"><div><dt>Procedencia</dt><dd>{sourceLabel(asset)}<span className="field-path">Estructura {inferred(asset) ? 'inferida de los datos' : 'declarada por el origen'}</span></dd></div><div><dt>Versión de metadatos</dt><dd>Versión {asset.metadata_version_number}, del {dateLabel(asset.metadata_version_created_at)}<span className="field-path">{asset.metadata_version_id}</span></dd></div><div><dt>Última revisión del origen</dt><dd>{dateLabel(asset.last_discovery_at)}</dd></div><div><dt>Etiquetas</dt><dd>{asset.tags.length ? asset.tags.join(', ') : 'Sin etiquetas'}</dd></div></dl>
    <section aria-labelledby="dictionary-heading"><div className="section-heading"><h3 id="dictionary-heading">Diccionario de datos</h3><span>Página {fields.meta.page_info.page}</span></div>
      {inferred(asset) ? <p className="dictionary-note">El archivo no declara tipos, nulos ni claves. Los tipos y nulos se dedujeron de los datos analizados y pueden no cumplirse en otros registros.</p> : null}
      {fields.data.length ? <div className="table-scroll" role="region" aria-label="Campos del activo" tabIndex={0}><table className="stack-table catalog-fields"><caption className="sr-only">Campos de {asset.name} en la versión consultada</caption><thead><tr><th scope="col">Campo</th><th scope="col">Tipo de origen</th><th scope="col">Admite nulos</th><th scope="col">Claves</th><th scope="col">Descripción</th></tr></thead><tbody>{fields.data.map(field => <tr key={field.id}><th scope="row"><span className="field-name">{field.name}</span><span className="field-path">{field.path}</span>{field.status === 'missing' ? <span className="field-missing">Ausente en el origen</span> : null}</th><td>{typeLabel(field)}</td><td>{nullableLabel(field, inferred(asset))}</td><td>{field.keys === null ? 'No determinado' : field.keys.length ? <span>{field.keys.map(key => <span className="field-key" key={`${key.kind}:${key.name}`}>{keyLabel(key)}</span>)}</span> : 'Ninguna'}</td><td><span>{field.business_description || 'Sin descripción'}{field.synonyms.length ? <span className="field-path">Sinónimos: {field.synonyms.join(', ')}</span> : null}</span></td></tr>)}</tbody></table></div> : <div className="empty" role="status"><h4>No hay campos en esta página</h4><p>El activo está disponible, pero esta consulta no devuelve campos.</p></div>}
      <div className="pagination"><button className="secondary" disabled={page === 1} onClick={() => go(page - 1)}>Anterior</button><span>Se consulta una versión fija por página.</span><button className="secondary" disabled={!fields.meta.page_info.has_next} onClick={() => go(page + 1)}>Siguiente</button></div>
    </section>
    {gateway.reads&&asset.kind==='csv_dataset'&&(permit('tc13.reads.receipts.read')||permit('tc13.reads.create')&&permit('tc13.content.read'))?<ReadCsv key={projectId+':'+assetId+':'+asset.metadata_version_id+':'+fields.data.map(f=>f.id).join(',')} api={gateway.reads} project={projectId} asset={assetId} version={asset.metadata_version_id} fields={fields.data} canCreate={!archived&&permit('tc13.reads.create')&&permit('tc13.content.read')} canReceipt={permit('tc13.reads.receipts.read')} expired={onExpired}/>:null}
  </article>;
}
