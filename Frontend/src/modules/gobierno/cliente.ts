import { aborted, ApiError, UUID } from '@/shared/errors';
import type {
  CambiosPolitica, DatosFicha, EntradaCronologia, EstadoPolitica, Evaluacion, Evento, Ficha, FiltroAuditoria, FiltroPoliticas,
  Comparacion, GobiernoClient, Grafo, NuevaRelacion, Relacion, NuevaPolitica, NuevaRegla, Pagina, Politica, Resumen, TipoVersionable, Version,
} from './tipos';
import { CATEGORIAS, CLASIFICACIONES, ESTADOS_CUMPLIMIENTO, ESTADOS_POLITICA, RESULTADOS, SECCIONES, TIPOS_CAMBIO, TIPOS_RELACION, DIRECCIONES } from './tipos';

type Respuesta<T> = { data: T; meta: { request_id: string; page_info?: { page: number; page_size: number; returned_count: number; has_next: boolean } } };

const PAGINA = 25;
const valido = (condicion: boolean) => { if (!condicion) throw new ApiError(502, 'INVALID_RESPONSE'); };
const id = (valor: string) => { if (!UUID.test(valor)) throw new ApiError(422, 'INVALID_IDENTIFIER'); return valor; };
const uuidONulo = (valor: unknown) => valor === null || (typeof valor === 'string' && UUID.test(valor));

function politica(p: Politica, project: string) {
  valido(UUID.test(p?.id ?? '') && p.project_id === project && typeof p.name === 'string' && CATEGORIAS.includes(p.category)
    && ESTADOS_POLITICA.includes(p.status) && Number.isSafeInteger(p.revision)
    && Array.isArray(p.asset_ids) && p.asset_ids.every(a => UUID.test(a))
    && Array.isArray(p.rules) && p.rules.every(r => UUID.test(r?.id ?? '') && typeof r.type === 'string'));
}
function ficha(f: Ficha, project: string, asset: string) {
  valido(f?.project_id === project && f.asset_id === asset && uuidONulo(f.owner_id) && Number.isSafeInteger(f.revision)
    && (f.classification === null || CLASIFICACIONES.includes(f.classification)));
}
function evaluacion(e: Evaluacion, project: string, asset: string) {
  valido(UUID.test(e?.id ?? '') && e.project_id === project && e.asset_id === asset && ESTADOS_CUMPLIMIENTO.includes(e.status) && Array.isArray(e.policies));
}
function relacion(r: Relacion, project: string) {
  valido(UUID.test(r?.id ?? '') && r.project_id === project && UUID.test(r.origin_asset_id ?? '') && UUID.test(r.target_asset_id ?? '')
    && r.origin_asset_id !== r.target_asset_id && TIPOS_RELACION.includes(r.type) && (r.status === 'ACTIVE' || r.status === 'RETIRED'));
}
function grafo(g: Grafo, project: string, asset: string) {
  valido(g?.asset_id === asset && DIRECCIONES.includes(g.direction) && Number.isSafeInteger(g.depth) && Array.isArray(g.nodes)
    && Array.isArray(g.relations) && typeof g.truncated === 'boolean'
    && g.nodes.every(n => UUID.test(n?.asset_id ?? '') && Number.isSafeInteger(n.distance)));
  g.relations.forEach(r => { relacion(r, project); valido(r.status === 'ACTIVE'); });
}
function version(v: Version, project: string, tipo: string, recurso: string) {
  valido(UUID.test(v?.id ?? '') && v.project_id === project && v.resource_type === tipo && v.resource_id === recurso
    && Number.isSafeInteger(v.number) && v.number >= 1 && uuidONulo(v.previous_version_id) && typeof v.state === 'string'
    && typeof v.reason === 'string' && typeof v.created_at === 'string');
}
function evento(e: Evento, project: string) {
  valido(UUID.test(e?.id ?? '') && e.project_id === project && typeof e.action === 'string' && RESULTADOS.includes(e.outcome) && typeof e.occurred_at === 'string');
}

/** Cliente HTTP de M3: misma sesión TICSESSION y CSRF que el resto de la plataforma, sin mezclar contextos. */
export function createGobiernoClient(fetcher: typeof fetch = fetch): GobiernoClient {
  async function pedir<T>(ruta: string, init: RequestInit = {}): Promise<Respuesta<T>> {
    let respuesta: Response;
    try {
      const signal = init.signal ? AbortSignal.any([init.signal, AbortSignal.timeout(15000)]) : AbortSignal.timeout(15000);
      respuesta = await fetcher(ruta, { ...init, signal, credentials: 'same-origin', cache: 'no-store', redirect: 'error', headers: { Accept: 'application/json', ...init.headers } });
    } catch (error) { if (aborted(error)) throw error; throw new ApiError(0, 'CONNECTION_FAILED'); }
    const cuerpo = await respuesta.json().catch(() => null);
    if (!respuesta.ok) {
      const requestId = typeof cuerpo?.request_id === 'string' && UUID.test(cuerpo.request_id) ? cuerpo.request_id : undefined;
      throw new ApiError(respuesta.status, typeof cuerpo?.code === 'string' && /^[A-Z_]{1,80}$/.test(cuerpo.code) ? cuerpo.code : '', requestId);
    }
    if (!cuerpo || typeof cuerpo !== 'object' || !('data' in cuerpo) || !UUID.test(cuerpo.meta?.request_id ?? '')) throw new ApiError(502, 'INVALID_RESPONSE');
    return cuerpo;
  }
  async function csrf(): Promise<Record<string, string>> {
    const cuerpo = await pedir<{ header_name: string; token: string }>('/api/v1/auth/csrf');
    if (cuerpo.data.header_name !== 'X-CSRF-TOKEN' || typeof cuerpo.data.token !== 'string' || !cuerpo.data.token) throw new ApiError(502, 'INVALID_RESPONSE');
    return { 'X-CSRF-TOKEN': cuerpo.data.token };
  }
  async function escribir<T>(metodo: 'POST' | 'PUT' | 'PATCH', ruta: string, datos?: unknown, revision?: number | null): Promise<T> {
    const cabeceras: Record<string, string> = { ...(await csrf()) };
    if (datos !== undefined) cabeceras['Content-Type'] = metodo === 'PATCH' ? 'application/merge-patch+json' : 'application/json';
    if (revision !== undefined && revision !== null) cabeceras['If-Match'] = `"${revision}"`;
    const cuerpo = await pedir<T>(ruta, { method: metodo, headers: cabeceras, body: datos === undefined ? undefined : JSON.stringify(datos) });
    return cuerpo.data;
  }
  async function lista<T>(ruta: string, consulta: URLSearchParams, page: number, validar: (item: T) => void, signal?: AbortSignal, tamano = PAGINA): Promise<Pagina<T>> {
    if (!Number.isSafeInteger(page) || page < 1) throw new ApiError(422);
    consulta.set('page', String(page)); consulta.set('page_size', String(tamano));
    const cuerpo = await pedir<T[]>(`${ruta}?${consulta}`, { signal });
    const info = cuerpo.meta.page_info;
    valido(Array.isArray(cuerpo.data) && cuerpo.data.length <= tamano && info?.page === page && info.page_size === tamano
      && info.returned_count === cuerpo.data.length && typeof info.has_next === 'boolean');
    cuerpo.data.forEach(validar);
    return { items: cuerpo.data, page, pageSize: tamano, hasNext: info!.has_next };
  }
  const base = (project: string) => `/api/v1/projects/${id(project)}`;
  const activo = (project: string, asset: string) => `${base(project)}/assets/${id(asset)}`;
  const versionesDe = (project: string, tipo: TipoVersionable, recurso: string) => {
    if (!/^gobierno\.[a-z_]+$/.test(tipo)) throw new ApiError(422, 'INVALID_IDENTIFIER');
    return `${base(project)}/versions/${tipo}/${id(recurso)}`;
  };
  async function cambiarPolitica(metodo: 'POST' | 'PATCH', project: string, actual: Politica, sufijo: string, datos: unknown) {
    const p = await escribir<Politica>(metodo, `${base(project)}/governance-policies/${id(actual.id)}${sufijo}`, datos, actual.revision);
    politica(p, project); valido(p.id === actual.id); return p;
  }

  return {
    async resumen(project, asset, signal) {
      const cuerpo = await pedir<Resumen>(`${activo(project, asset)}/governance-summary`, { signal });
      const r = cuerpo.data;
      valido(r?.project_id === project && r.asset_id === asset && Array.isArray(r.policies) && Array.isArray(r.unauthorized_sections)
        && r.unauthorized_sections.every(s => SECCIONES.includes(s)));
      if (r.governance_profile) ficha(r.governance_profile, project, asset);
      if (r.latest_compliance) evaluacion(r.latest_compliance, project, asset);
      r.policies.forEach(p => politica(p.policy, project));
      if (r.direct_lineage) grafo(r.direct_lineage, project, asset);
      return r;
    },
    historial: (project, asset, page, signal) => lista<EntradaCronologia>(`${activo(project, asset)}/governance-history`,
      new URLSearchParams(), page, e => { evento(e.event, project); valido(uuidONulo(e.version_id)); }, signal),
    async evaluar(project, asset) {
      const e = await escribir<Evaluacion>('POST', `${activo(project, asset)}/compliance-evaluations`);
      evaluacion(e, project, asset); return e;
    },
    async guardarFicha(project, asset, revision, datos: DatosFicha) {
      const f = await escribir<Ficha>('PUT', `${activo(project, asset)}/governance-profile`, datos, revision);
      ficha(f, project, asset); return f;
    },
    politicas(project, filtro: FiltroPoliticas, page, signal) {
      const consulta = new URLSearchParams();
      if (filtro.q?.trim()) consulta.set('q', filtro.q.trim());
      if (filtro.status) consulta.set('status', filtro.status);
      if (filtro.category) consulta.set('category', filtro.category);
      return lista<Politica>(`${base(project)}/governance-policies`, consulta, page, p => politica(p, project), signal);
    },
    async crearPolitica(project, nueva: NuevaPolitica) {
      const p = await escribir<Politica>('POST', `${base(project)}/governance-policies`, nueva);
      politica(p, project); return p;
    },
    cambiarEstado: async (project, actual, status: EstadoPolitica, reason) => cambiarPolitica('POST', project, actual, '/status-changes', { status, reason }),
    editarPolitica: async (project, actual, cambios: CambiosPolitica) => cambiarPolitica('PATCH', project, actual, '', cambios),
    agregarRegla: async (project, actual, regla: NuevaRegla) => cambiarPolitica('POST', project, actual, '/rules', regla),
    quitarRegla: async (project, actual, ruleId, reason) => cambiarPolitica('POST', project, actual, '/rule-removals', { rule_id: id(ruleId), reason }),
    asociarActivo: async (project, actual, asset, reason) => cambiarPolitica('POST', project, actual, '/assets', { asset_id: id(asset), reason }),
    retirarActivo: async (project, actual, asset, reason) => cambiarPolitica('POST', project, actual, '/asset-removals', { asset_id: id(asset), reason }),
    async linaje(project, asset, direccion, profundidad, signal) {
      if (!DIRECCIONES.includes(direccion) || !Number.isSafeInteger(profundidad) || profundidad < 1 || profundidad > 5) throw new ApiError(422, 'INVALID_IDENTIFIER');
      const consulta = new URLSearchParams({ direction: direccion, depth: String(profundidad) });
      const g = (await pedir<Grafo>(`${activo(project, asset)}/lineage?${consulta}`, { signal })).data;
      grafo(g, project, asset); valido(g.direction === direccion && g.depth === profundidad);
      return g;
    },
    async registrarRelacion(project, nueva: NuevaRelacion) {
      const cuerpo = { ...nueva, origin_asset_id: id(nueva.origin_asset_id), target_asset_id: id(nueva.target_asset_id) };
      const r = await escribir<Relacion>('POST', `${base(project)}/lineage-relations`, cuerpo);
      relacion(r, project);
      valido(r.origin_asset_id === cuerpo.origin_asset_id && r.target_asset_id === cuerpo.target_asset_id && r.type === nueva.type);
      return r;
    },
    async retirarRelacion(project, idRelacion, reason) {
      const r = await escribir<Relacion>('POST', `${base(project)}/lineage-relations/${id(idRelacion)}/retirements`, { reason });
      relacion(r, project); valido(r.id === idRelacion && r.status === 'RETIRED');
      return r;
    },
    versiones: async (project, tipo, recurso, page, signal) =>
      lista<Version>(versionesDe(project, tipo, recurso), new URLSearchParams(), page, v => version(v, project, tipo, recurso), signal),
    async compararVersiones(project, tipo, recurso, desde, hasta, signal) {
      const consulta = new URLSearchParams({ from: id(desde), to: id(hasta) });
      const c = (await pedir<Comparacion>(`${versionesDe(project, tipo, recurso)}/comparison?${consulta}`, { signal })).data;
      version(c?.from, project, tipo, recurso); version(c.to, project, tipo, recurso);
      valido(c.from.id === desde && c.to.id === hasta && Array.isArray(c.changes)
        && c.changes.every(x => typeof x?.field === 'string' && TIPOS_CAMBIO.includes(x.change_type)));
      return c;
    },
    auditoria(project, filtro: FiltroAuditoria, page, signal, tamano) {
      const consulta = new URLSearchParams();
      if (filtro.action?.trim()) consulta.set('action', filtro.action.trim());
      if (filtro.outcome) consulta.set('outcome', filtro.outcome);
      if (filtro.from) consulta.set('from', filtro.from);
      if (filtro.to) consulta.set('to', filtro.to);
      return lista<Evento>(`${base(project)}/audit-events`, consulta, page, e => evento(e, project), signal, tamano);
    },
  };
}
