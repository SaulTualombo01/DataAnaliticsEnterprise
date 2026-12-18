import { aborted, ApiError, UUID } from '@/shared/errors';
import type {
  DatosFicha, EntradaCronologia, EstadoPolitica, Evaluacion, Evento, Ficha, FiltroAuditoria, FiltroPoliticas, GobiernoClient,
  NuevaPolitica, Pagina, Politica, Resumen,
} from './tipos';
import { CATEGORIAS, CLASIFICACIONES, ESTADOS_CUMPLIMIENTO, ESTADOS_POLITICA, RESULTADOS, SECCIONES } from './tipos';

type Respuesta<T> = { data: T; meta: { request_id: string; page_info?: { page: number; page_size: number; returned_count: number; has_next: boolean } } };

const PAGINA = 25;
const valido = (condicion: boolean) => { if (!condicion) throw new ApiError(502, 'INVALID_RESPONSE'); };
const id = (valor: string) => { if (!UUID.test(valor)) throw new ApiError(422, 'INVALID_IDENTIFIER'); return valor; };
const uuidONulo = (valor: unknown) => valor === null || (typeof valor === 'string' && UUID.test(valor));

function politica(p: Politica, project: string) {
  valido(UUID.test(p?.id ?? '') && p.project_id === project && typeof p.name === 'string' && CATEGORIAS.includes(p.category)
    && ESTADOS_POLITICA.includes(p.status) && Number.isSafeInteger(p.revision) && Array.isArray(p.asset_ids) && Array.isArray(p.rules));
}
function ficha(f: Ficha, project: string, asset: string) {
  valido(f?.project_id === project && f.asset_id === asset && uuidONulo(f.owner_id) && Number.isSafeInteger(f.revision)
    && (f.classification === null || CLASIFICACIONES.includes(f.classification)));
}
function evaluacion(e: Evaluacion, project: string, asset: string) {
  valido(UUID.test(e?.id ?? '') && e.project_id === project && e.asset_id === asset && ESTADOS_CUMPLIMIENTO.includes(e.status) && Array.isArray(e.policies));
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
  async function escribir<T>(metodo: 'POST' | 'PUT', ruta: string, datos?: unknown, revision?: number | null): Promise<T> {
    const cabeceras: Record<string, string> = { ...(await csrf()) };
    if (datos !== undefined) cabeceras['Content-Type'] = 'application/json';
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

  return {
    async resumen(project, asset, signal) {
      const cuerpo = await pedir<Resumen>(`${activo(project, asset)}/governance-summary`, { signal });
      const r = cuerpo.data;
      valido(r?.project_id === project && r.asset_id === asset && Array.isArray(r.policies) && Array.isArray(r.unauthorized_sections)
        && r.unauthorized_sections.every(s => SECCIONES.includes(s)));
      if (r.governance_profile) ficha(r.governance_profile, project, asset);
      if (r.latest_compliance) evaluacion(r.latest_compliance, project, asset);
      r.policies.forEach(p => politica(p.policy, project));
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
    async cambiarEstado(project, actual: Politica, status: EstadoPolitica, reason: string) {
      const p = await escribir<Politica>('POST', `${base(project)}/governance-policies/${id(actual.id)}/status-changes`, { status, reason }, actual.revision);
      politica(p, project); return p;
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
