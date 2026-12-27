// Forma de los recursos de M3 según docs/contratos/m3/gobierno-http.openapi.json.
export const CATEGORIAS = ['CLASIFICACION', 'PRIVACIDAD', 'RETENCION', 'CALIDAD', 'ACCESO', 'OTRA'] as const;
export const ESTADOS_POLITICA = ['DRAFT', 'ACTIVE', 'INACTIVE', 'RETIRED'] as const;
export const CLASIFICACIONES = ['PUBLICA', 'INTERNA', 'CONFIDENCIAL', 'RESTRINGIDA'] as const;
export const ESTADOS_CUMPLIMIENTO = ['COMPLIANT', 'NON_COMPLIANT', 'INDETERMINATE', 'NOT_APPLICABLE'] as const;
export const RESULTADOS = ['SUCCESS', 'FAILURE', 'DENIED'] as const;
export const SECCIONES = ['FICHA', 'POLITICAS', 'CUMPLIMIENTO', 'LINAJE'] as const;
export const TIPOS_RELACION = ['COPIA', 'TRANSFORMA', 'AGREGA', 'ALIMENTA'] as const;
export const DIRECCIONES = ['AMBOS', 'ORIGENES', 'DESTINOS'] as const;
export const TIPOS_CAMBIO = ['AGREGADO', 'ELIMINADO', 'MODIFICADO'] as const;
export const TIPOS_REGLA = ['REQUIERE_RESPONSABLE', 'REQUIERE_CLASIFICACION', 'CLASIFICACION_MINIMA', 'CALIDAD_APROBADA'] as const;

export type Categoria = typeof CATEGORIAS[number];
export type EstadoPolitica = typeof ESTADOS_POLITICA[number];
export type Clasificacion = typeof CLASIFICACIONES[number];
export type EstadoCumplimiento = typeof ESTADOS_CUMPLIMIENTO[number];
export type ResultadoEvento = typeof RESULTADOS[number];
export type Seccion = typeof SECCIONES[number];
export type TipoRegla = typeof TIPOS_REGLA[number];
export type TipoCambio = typeof TIPOS_CAMBIO[number];
export type TipoRelacion = typeof TIPOS_RELACION[number];
export type Direccion = typeof DIRECCIONES[number];
/** Recursos de M3 con versiones que muestra la pantalla; el servidor solo publica tipos gobierno.*. */
export type TipoVersionable = 'gobierno.politica' | 'gobierno.ficha_activo';

export type Regla = { id: string; type: string; parameter: string | null };
export type Politica = {
  id: string; project_id: string; name: string; description: string; category: Categoria; owner_id: string;
  status: EstadoPolitica; revision: number; current_version_id: string; asset_ids: string[]; rules: Regla[];
  created_at: string; created_by: string; updated_at: string;
};
export type PoliticaAplicable = { policy: Politica; applicable: boolean };
export type Ficha = {
  project_id: string; asset_id: string; owner_id: string | null; classification: Clasificacion | null; revision: number;
  current_version_id: string; updated_at: string; updated_by: string;
};
export type ResultadoRegla = { rule_id: string; type: string; parameter: string | null; status: EstadoCumplimiento; reason: string | null };
export type ResultadoPolitica = {
  policy_id: string; policy_name: string; policy_version_id: string; status: EstadoCumplimiento; reason: string | null;
  rules: ResultadoRegla[];
};
export type Evaluacion = {
  id: string; project_id: string; asset_id: string; status: EstadoCumplimiento; evaluated_at: string; evaluated_by: string;
  profile_version_id: string | null; audit_event_id: string; policies: ResultadoPolitica[];
};
export type Relacion = {
  id: string; project_id: string; origin_asset_id: string; target_asset_id: string; type: TipoRelacion; description: string;
  status: 'ACTIVE' | 'RETIRED'; current_version_id: string; created_at: string; created_by: string; retired_at: string | null; retired_by: string | null;
};
export type Grafo = {
  asset_id: string; direction: Direccion; depth: number; nodes: { asset_id: string; distance: number }[];
  relations: Relacion[]; truncated: boolean;
};
export type NuevaRelacion = { origin_asset_id: string; target_asset_id: string; type: TipoRelacion; description: string | null; reason: string };
export type Resumen = {
  project_id: string; asset_id: string; governance_profile: Ficha | null; policies: PoliticaAplicable[];
  latest_compliance: Evaluacion | null; direct_lineage: Grafo | null; unauthorized_sections: Seccion[];
};
export type Evento = {
  id: string; actor_type: string; actor_id: string | null; organization_id: string | null; project_id: string | null;
  resource_type: string; resource_id: string | null; action: string; occurred_at: string; outcome: ResultadoEvento;
  request_id: string | null; safe_details: string;
};
export type Version = {
  id: string; project_id: string; resource_type: string; resource_id: string; number: number; previous_version_id: string | null;
  created_at: string; actor_type: string; actor_id: string; reason: string; representation_version: number; state: string;
  content_hash: string; audit_event_id: string | null;
};
/** old_value y new_value llegan en JSON canónico: "\"ACTIVE\"", null, ["…"]. */
export type CambioVersion = { field: string; change_type: TipoCambio; old_value: string | null; new_value: string | null };
export type Comparacion = { from: Version; to: Version; changes: CambioVersion[] };
export type EntradaCronologia = { event: Evento; version_id: string | null; created_version: boolean };
export type Pagina<T> = { items: T[]; page: number; pageSize: number; hasNext: boolean };

export type FiltroPoliticas = { q?: string; status?: EstadoPolitica; category?: Categoria };
export type FiltroAuditoria = { action?: string; outcome?: ResultadoEvento; from?: string; to?: string };
export type NuevaPolitica = { name: string; description: string | null; category: Categoria; owner_id: string };
/** JSON Merge Patch: un campo ausente no cambia; description null la deja vacía. */
export type CambiosPolitica = { name?: string; description?: string | null; category?: Categoria; owner_id?: string; reason: string };
export type NuevaRegla = { type: TipoRegla; parameter: Clasificacion | null; reason: string };
export type DatosFicha = { owner_id: string | null; classification: Clasificacion | null; reason: string };

/** Mayor tamaño de página que admite el contrato. */
export const TAMANO_MAXIMO = 100;

/** Operaciones de M3 que usa la pantalla. La implementación real es HTTP; la de demostración, en memoria. */
export interface GobiernoClient {
  resumen(project: string, asset: string, signal?: AbortSignal): Promise<Resumen>;
  historial(project: string, asset: string, page: number, signal?: AbortSignal): Promise<Pagina<EntradaCronologia>>;
  evaluar(project: string, asset: string): Promise<Evaluacion>;
  guardarFicha(project: string, asset: string, revision: number | null, datos: DatosFicha): Promise<Ficha>;
  politicas(project: string, filtro: FiltroPoliticas, page: number, signal?: AbortSignal): Promise<Pagina<Politica>>;
  crearPolitica(project: string, nueva: NuevaPolitica): Promise<Politica>;
  cambiarEstado(project: string, politica: Politica, status: EstadoPolitica, reason: string): Promise<Politica>;
  editarPolitica(project: string, politica: Politica, cambios: CambiosPolitica): Promise<Politica>;
  agregarRegla(project: string, politica: Politica, regla: NuevaRegla): Promise<Politica>;
  quitarRegla(project: string, politica: Politica, ruleId: string, reason: string): Promise<Politica>;
  asociarActivo(project: string, politica: Politica, asset: string, reason: string): Promise<Politica>;
  retirarActivo(project: string, politica: Politica, asset: string, reason: string): Promise<Politica>;
  linaje(project: string, asset: string, direccion: Direccion, profundidad: number, signal?: AbortSignal): Promise<Grafo>;
  registrarRelacion(project: string, nueva: NuevaRelacion): Promise<Relacion>;
  retirarRelacion(project: string, relacion: string, reason: string): Promise<Relacion>;
  versiones(project: string, tipo: TipoVersionable, recurso: string, page: number, signal?: AbortSignal): Promise<Pagina<Version>>;
  compararVersiones(project: string, tipo: TipoVersionable, recurso: string, desde: string, hasta: string, signal?: AbortSignal): Promise<Comparacion>;
  auditoria(project: string, filtro: FiltroAuditoria, page: number, signal?: AbortSignal, tamano?: number): Promise<Pagina<Evento>>;
}

/** Permisos m3.* que condicionan la interfaz; el servidor los vuelve a comprobar siempre. */
export const PERMISOS = {
  resumen: 'm3.history.read',
  auditoria: 'm3.audit.read',
  politicasLeer: 'm3.policies.read',
  politicasCrear: 'm3.policies.create',
  politicasEditar: 'm3.policies.update',
  politicasCicloVida: 'm3.policies.lifecycle',
  politicasReglas: 'm3.policies.rules.manage',
  politicasActivos: 'm3.policies.assets.manage',
  fichaActualizar: 'm3.asset_profiles.update',
  evaluar: 'm3.compliance.evaluate',
  linajeAdministrar: 'm3.lineage.manage',
} as const;
