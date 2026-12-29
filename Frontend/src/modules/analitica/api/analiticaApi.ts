import { ApiError, UUID } from '../../../shared/errors';

/** Tipos del contrato M4 Analítica HTTP 0.3.0 (snake_case, envoltura {data, meta}). */

export type KpiCode =
  | 'DQ_VALIDEZ' | 'DQ_UNICIDAD' | 'VOL_FILAS' | 'VOL_VARIACION'
  | 'COMP_COLUMNA' | 'COMP_ACTIVO' | 'PERF_LATENCIA_LECTURA' | 'PERF_THROUGHPUT'
  | 'TICKET_PROMEDIO';

export type KpiCategory = 'calidad' | 'volumen' | 'completitud' | 'rendimiento' | 'comercial';

export type KpiStatus = 'ok' | 'warning' | 'critical' | 'not_evaluable';

export type ExecutionState = 'completed' | 'partial' | 'empty';

export type NotEvaluableReason =
  | 'PARTIAL_INPUT' | 'EMPTY_INPUT' | 'NO_ROWS_IN_WINDOW' | 'DUPLICATE_KEY'
  | 'ANOMALOUS_ROWS_EXCEED_TOLERANCE' | 'MISSING_REQUIRED_FIELDS' | 'KPI_NOT_IMPLEMENTED';

export type TimeWindow = { from: string; to: string };

export type KpiEvaluateRequest = {
  asset_id: string;
  kpi_codes: KpiCode[];
  window?: TimeWindow;
};

export type Scope = {
  complete: boolean;
  rows_evaluated: number;
  reason: string | null;
  rows_excluded: number;
  exclusion_reasons: string[];
  expected_rows: number | null;
  coverage_ratio: number | null;
};

export type KpiResult = {
  kpi_code: KpiCode;
  category: KpiCategory;
  value: number | null;
  unit: string;
  status: KpiStatus;
  threshold_warning: number | null;
  threshold_critical: number | null;
  not_evaluable_reason: NotEvaluableReason | null;
};

export type KpiEvaluateResponse = {
  evaluation_id: string;
  read_id: string | null;
  source_id: string | null;
  metadata_version_id: string | null;
  asset_id: string;
  execution_state: ExecutionState;
  scope: Scope;
  evaluated_at: string;
  results: KpiResult[];
};

export type KpiEvaluateEnvelope = { data: KpiEvaluateResponse; meta: { request_id: string } };

/** Etiquetas legibles para los estados de evaluación y motivos de no-evaluable. */
export const ESTADO_LABEL: Record<ExecutionState, string> = {
  completed: 'Completado',
  partial: 'Parcial (lectura incompleta)',
  empty: 'Sin filas',
};

export const MOTIVO_LABEL: Record<NotEvaluableReason, string> = {
  PARTIAL_INPUT: 'Lectura parcial: sin valor final.',
  EMPTY_INPUT: 'No hay filas en el activo.',
  NO_ROWS_IN_WINDOW: 'Sin filas válidas en la ventana seleccionada.',
  DUPLICATE_KEY: 'Clave de pedido duplicada: la evaluación se invalida.',
  ANOMALOUS_ROWS_EXCEED_TOLERANCE: 'Filas excluidas por anomalías (tolerancia cero).',
  MISSING_REQUIRED_FIELDS: 'Faltan campos requeridos en el activo.',
  KPI_NOT_IMPLEMENTED: 'Este KPI aún no está implementado.',
};

/** Códigos de KPI que aún no están implementados (según contrato 0.3.0). */
export const KPIS_NO_IMPLEMENTADOS: KpiCode[] = [
  'DQ_VALIDEZ', 'DQ_UNICIDAD', 'VOL_FILAS', 'VOL_VARIACION',
  'COMP_COLUMNA', 'COMP_ACTIVO', 'PERF_LATENCIA_LECTURA', 'PERF_THROUGHPUT',
];

export const KPI_TICKET_PROMEDIO: KpiCode = 'TICKET_PROMEDIO';

const identifier = (id: string): string => { if (!UUID.test(id)) throw new ApiError(422, 'INVALID_IDENTIFIER'); return id; };

/** Cliente HTTP de M4 Analítica: reusa sesión TICSESSION y CSRF X-CSRF-TOKEN del shell. */
export function createAnaliticaApi(fetcher: typeof fetch = fetch) {
  async function pedir<T>(ruta: string, init: RequestInit = {}): Promise<{ data: T; meta: { request_id: string } }> {
    let respuesta: Response;
    try {
      const signal = init.signal ? AbortSignal.any([init.signal, AbortSignal.timeout(15000)]) : AbortSignal.timeout(15000);
      respuesta = await fetcher(ruta, {
        ...init, signal, credentials: 'same-origin', cache: 'no-store', redirect: 'error',
        headers: { Accept: 'application/json', ...init.headers },
      });
    } catch (error) { if ((error as DOMException)?.name === 'AbortError') throw error; throw new ApiError(0, 'CONNECTION_FAILED'); }
    const cuerpo = await respuesta.json().catch(() => null);
    if (!respuesta.ok) {
      const requestId = typeof cuerpo?.request_id === 'string' && UUID.test(cuerpo.request_id) ? cuerpo.request_id : undefined;
      throw new ApiError(respuesta.status, typeof cuerpo?.code === 'string' && /^[A-Z_]{1,80}$/.test(cuerpo.code) ? cuerpo.code : '', requestId);
    }
    if (!cuerpo || typeof cuerpo !== 'object' || !('data' in cuerpo) || !UUID.test(cuerpo.meta?.request_id ?? '')) throw new ApiError(502, 'INVALID_RESPONSE');
    return cuerpo as { data: T; meta: { request_id: string } };
  }

  async function csrf(): Promise<Record<string, string>> {
    const cuerpo = await pedir<{ header_name: string; token: string }>('/api/v1/auth/csrf');
    if (cuerpo.data.header_name !== 'X-CSRF-TOKEN' || typeof cuerpo.data.token !== 'string' || !cuerpo.data.token) throw new ApiError(502, 'INVALID_RESPONSE');
    return { 'X-CSRF-TOKEN': cuerpo.data.token };
  }

  async function escribir<T>(ruta: string, datos: unknown, signal?: AbortSignal): Promise<T> {
    const cabeceras: Record<string, string> = { ...(await csrf()), 'Content-Type': 'application/json' };
    const cuerpo = await pedir<T>(ruta, { method: 'POST', headers: cabeceras, body: JSON.stringify(datos), signal });
    return cuerpo.data;
  }

  const base = (project: string) => `/api/v1/projects/${identifier(project)}/analytics`;

  return {
    /** POST .../kpis/evaluate (contrato 0.3.0). Requiere sesión y CSRF. */
    async evaluarKpis(project: string, solicitud: KpiEvaluateRequest, signal?: AbortSignal): Promise<KpiEvaluateResponse> {
      identifier(project);
      const datos = await escribir<KpiEvaluateResponse>(`${base(project)}/kpis/evaluate`, solicitud, signal);
      if (datos.asset_id !== solicitud.asset_id) throw new ApiError(502, 'INVALID_RESPONSE');
      if (!Array.isArray(datos.results) || datos.results.length === 0) throw new ApiError(502, 'INVALID_RESPONSE');
      return datos;
    },
  };
}

export type AnaliticaApi = ReturnType<typeof createAnaliticaApi>;
