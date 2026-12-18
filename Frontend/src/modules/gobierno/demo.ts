import { ApiError } from '@/shared/errors';
import type {
  EntradaCronologia, Evaluacion, Evento, Ficha, GobiernoClient, Grafo, Pagina, Politica, Relacion, ResultadoPolitica,
} from './tipos';

// Datos sintéticos con la misma forma que las respuestas reales de M3. No son datos de negocio.
export const DEMO = {
  proyecto: '2f66e241-dd8b-508f-b5e1-85db372e9f2c',
  proyectoNombre: 'Comercio electrónico',
  activo: 'f5671a70-c3d1-58ad-b14d-5ec5501146bc',
  origen: '7c2e1f40-0b8a-4c55-9a1e-3f6d2b8c9e01',
  destino: '9a4d6c21-5e7f-4b3a-8c2d-1e0f9a8b7c62',
  responsable: '4b2a91e7-3c6d-4f8e-a1b2-c3d4e5f60718',
  actor: '00000000-0000-4000-8000-000000000001',
} as const;

const T0 = Date.parse('2026-12-01T15:00:00Z');
const hace = (minutos: number) => new Date(T0 - minutos * 60_000).toISOString();
const uuid = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
const PAGINA = 25;
const espera = (signal?: AbortSignal) => new Promise<void>((resolver, rechazar) => {
  const t = setTimeout(resolver, 450);
  signal?.addEventListener('abort', () => { clearTimeout(t); rechazar(new DOMException('Aborted', 'AbortError')); });
});
const pagina = <T,>(todo: T[], page: number, tamano = PAGINA): Pagina<T> =>
  ({ items: todo.slice((page - 1) * tamano, page * tamano), page, pageSize: tamano, hasNext: todo.length > page * tamano });

function politica(n: number, name: string, category: Politica['category'], status: Politica['status'], rules: Politica['rules']): Politica {
  return {
    id: uuid(100 + n), project_id: DEMO.proyecto, name, description: '', category, owner_id: DEMO.responsable, status,
    revision: 1, current_version_id: uuid(200 + n), asset_ids: [DEMO.activo], rules, created_at: hace(9000 - n * 60),
    created_by: DEMO.actor, updated_at: hace(4000 - n * 60),
  };
}

function evento(n: number, minutos: number, action: string, outcome: Evento['outcome'], resource_type = 'gobierno.politica', resource_id: string | null = DEMO.activo): Evento {
  return {
    id: uuid(500 + n), actor_type: 'USER', actor_id: DEMO.actor, organization_id: uuid(1), project_id: DEMO.proyecto, resource_type,
    resource_id, action, occurred_at: hace(minutos), outcome, request_id: uuid(900 + n), safe_details: '{}',
  };
}

const RUTINA: [string, string][] = [
  ['m3.compliance.evaluate', 'gobierno.evaluacion'], ['m1.assets.register', 'catalogo.activo'], ['m3.policies.update', 'gobierno.politica'],
  ['m3.asset_profiles.update', 'gobierno.ficha_activo'], ['m3.lineage.create', 'gobierno.relacion_linaje'], ['m1.discovery.complete', 'catalogo.fuente'],
];

/** Actividad sintética de los seis meses anteriores, siempre con el mismo reparto, para otros activos del proyecto. */
function actividadPrevia(): Evento[] {
  const eventos: Evento[] = [];
  const hoy = new Date();
  for (let d = 1; d < 180; d++) {
    const fecha = new Date(hoy.getFullYear(), hoy.getMonth(), hoy.getDate() - d, 17);
    const ruido = (d * 7919 + 13) % 11;
    const laborable = fecha.getDay() % 6 !== 0;
    const cantidad = laborable ? Math.max(0, ruido - 4 - (d % 37 > 28 ? 3 : 0)) : Number(ruido === 10);
    for (let i = 0; i < cantidad; i++) {
      const n = d * 10 + i;
      const [accion, tipo] = RUTINA[(n * 5 + d) % RUTINA.length];
      const resultado = n % 23 === 0 ? 'FAILURE' : n % 17 === 0 ? 'DENIED' : 'SUCCESS';
      eventos.push({ ...evento(2000 + n, 0, accion, resultado, tipo, uuid(3000 + (n % 9))), occurred_at: new Date(fecha.getTime() - i * 47 * 60_000).toISOString() });
    }
  }
  return eventos;
}

/** Cliente en memoria para el modo demostración: aplica las mismas reglas visibles que el servidor. */
export function createGobiernoDemo(): GobiernoClient {
  let politicas: Politica[] = [
    politica(1, 'Datos personales protegidos', 'PRIVACIDAD', 'ACTIVE', [{ id: uuid(301), type: 'REQUIERE_RESPONSABLE', parameter: null }]),
    politica(2, 'Clasificación mínima de ventas', 'CLASIFICACION', 'ACTIVE', [{ id: uuid(302), type: 'CLASIFICACION_MINIMA', parameter: 'CONFIDENCIAL' }]),
    politica(3, 'Calidad aprobada antes de publicar', 'CALIDAD', 'ACTIVE', [{ id: uuid(303), type: 'CALIDAD_APROBADA', parameter: null }]),
    politica(4, 'Retención de pedidos', 'RETENCION', 'DRAFT', []),
  ];
  let ficha: Ficha | null = {
    project_id: DEMO.proyecto, asset_id: DEMO.activo, owner_id: DEMO.responsable, classification: 'CONFIDENCIAL', revision: 2,
    current_version_id: uuid(401), updated_at: hace(20), updated_by: DEMO.actor,
  };
  const eventos: Evento[] = [
    evento(1, 20, 'm3.asset_profiles.update', 'SUCCESS', 'gobierno.ficha_activo'),
    evento(2, 90, 'm3.compliance.evaluate', 'SUCCESS', 'gobierno.evaluacion'),
    evento(3, 400, 'm3.policies.update', 'DENIED'),
    evento(4, 1500, 'm3.policies.lifecycle', 'SUCCESS'),
    evento(5, 1600, 'm3.lineage.create', 'SUCCESS', 'gobierno.relacion_linaje'),
    evento(6, 3000, 'm1.discovery.complete', 'FAILURE', 'catalogo.fuente', uuid(7)),
    evento(7, 3100, 'm1.assets.register', 'SUCCESS', 'catalogo.activo'),
    evento(8, 4400, 'm3.policies.create', 'SUCCESS'),
  ];
  const previa = actividadPrevia();
  const relaciones: Relacion[] = [
    { id: uuid(601), project_id: DEMO.proyecto, origin_asset_id: DEMO.origen, target_asset_id: DEMO.activo, type: 'TRANSFORMA', description: 'Limpieza de pedidos', status: 'ACTIVE', current_version_id: uuid(701), created_at: hace(1600), created_by: DEMO.actor, retired_at: null, retired_by: null },
    { id: uuid(602), project_id: DEMO.proyecto, origin_asset_id: DEMO.activo, target_asset_id: DEMO.destino, type: 'ALIMENTA', description: 'KPI de ticket promedio', status: 'ACTIVE', current_version_id: uuid(702), created_at: hace(1550), created_by: DEMO.actor, retired_at: null, retired_by: null },
  ];
  let ultima: Evaluacion | null = null;

  function exigirProyecto(project: string) { if (project !== DEMO.proyecto) throw new ApiError(404, 'RESOURCE_NOT_FOUND'); }
  function exigirActivo(project: string, asset: string) { exigirProyecto(project); if (asset !== DEMO.activo) throw new ApiError(404, 'RESOURCE_NOT_FOUND'); }

  function evaluarAhora(): Evaluacion {
    const activas = politicas.filter(p => p.status === 'ACTIVE' && p.asset_ids.includes(DEMO.activo));
    const resultados: ResultadoPolitica[] = activas.map(p => {
      const reglas = p.rules.map(r => {
        const estado = r.type === 'CALIDAD_APROBADA' ? 'INDETERMINATE'
          : r.type === 'REQUIERE_RESPONSABLE' ? (ficha?.owner_id ? 'COMPLIANT' : 'NON_COMPLIANT')
          : (ficha?.classification === 'CONFIDENCIAL' || ficha?.classification === 'RESTRINGIDA') ? 'COMPLIANT' : 'NON_COMPLIANT';
        const motivo = estado === 'COMPLIANT' ? 'CUMPLE' : r.type === 'CALIDAD_APROBADA' ? 'CALIDAD_SIN_EVALUAR'
          : r.type === 'REQUIERE_RESPONSABLE' ? 'FALTA_RESPONSABLE' : 'CLASIFICACION_INSUFICIENTE';
        return { rule_id: r.id, type: r.type, parameter: r.parameter, status: estado as Evaluacion['status'], reason: motivo };
      });
      const estado = reglas.some(r => r.status === 'NON_COMPLIANT') ? 'NON_COMPLIANT' : reglas.some(r => r.status === 'INDETERMINATE') ? 'INDETERMINATE' : reglas.length ? 'COMPLIANT' : 'NOT_APPLICABLE';
      return { policy_id: p.id, policy_name: p.name, policy_version_id: p.current_version_id, status: estado as Evaluacion['status'], reason: reglas.length ? null : 'SIN_REGLAS', rules: reglas };
    });
    const global = resultados.some(r => r.status === 'NON_COMPLIANT') ? 'NON_COMPLIANT' : resultados.some(r => r.status === 'INDETERMINATE') ? 'INDETERMINATE' : resultados.length ? 'COMPLIANT' : 'NOT_APPLICABLE';
    return { id: crypto.randomUUID(), project_id: DEMO.proyecto, asset_id: DEMO.activo, status: global, evaluated_at: new Date().toISOString(), evaluated_by: DEMO.actor, profile_version_id: ficha?.current_version_id ?? null, audit_event_id: crypto.randomUUID(), policies: resultados };
  }
  ultima = evaluarAhora();
  ultima = { ...ultima, evaluated_at: hace(90) };

  function registrar(action: string, resource_type: string) {
    eventos.unshift({ ...evento(eventos.length + 20, 0, action, 'SUCCESS', resource_type), id: crypto.randomUUID(), occurred_at: new Date().toISOString() });
  }

  const grafo = (): Grafo => ({
    asset_id: DEMO.activo, direction: 'AMBOS', depth: 1, truncated: false, relations: relaciones,
    nodes: [{ asset_id: DEMO.origen, distance: -1 }, { asset_id: DEMO.activo, distance: 0 }, { asset_id: DEMO.destino, distance: 1 }],
  });

  return {
    async resumen(project, asset, signal) {
      await espera(signal); exigirActivo(project, asset);
      return {
        project_id: project, asset_id: asset, governance_profile: ficha,
        policies: politicas.filter(p => p.asset_ids.includes(asset)).map(p => ({ policy: p, applicable: p.status === 'ACTIVE' })),
        latest_compliance: ultima, direct_lineage: grafo(), unauthorized_sections: [],
      };
    },
    async historial(project, asset, page, signal) {
      await espera(signal); exigirActivo(project, asset);
      const entradas: EntradaCronologia[] = eventos.filter(e => e.resource_id === asset || e.resource_type !== 'catalogo.fuente')
        .map(e => ({ event: e, version_id: e.action.endsWith('.update') && e.outcome === 'SUCCESS' ? uuid(800) : null, created_version: e.action.endsWith('.update') && e.outcome === 'SUCCESS' }));
      return pagina(entradas, page);
    },
    async evaluar(project, asset) {
      await espera(); exigirActivo(project, asset);
      ultima = evaluarAhora(); registrar('m3.compliance.evaluate', 'gobierno.evaluacion');
      return ultima;
    },
    async guardarFicha(project, asset, revision, datos) {
      await espera(); exigirActivo(project, asset);
      if ((ficha?.revision ?? null) !== revision) throw new ApiError(412, 'PRECONDITION_FAILED');
      if (datos.owner_id && ![DEMO.responsable, DEMO.actor].includes(datos.owner_id as typeof DEMO.actor)) throw new ApiError(422, 'VALIDATION_ERROR');
      ficha = { project_id: project, asset_id: asset, owner_id: datos.owner_id, classification: datos.classification, revision: (ficha?.revision ?? -1) + 1, current_version_id: crypto.randomUUID(), updated_at: new Date().toISOString(), updated_by: DEMO.actor };
      registrar('m3.asset_profiles.update', 'gobierno.ficha_activo');
      return ficha;
    },
    async politicas(project, filtro, page, signal) {
      await espera(signal); exigirProyecto(project);
      const texto = filtro.q?.trim().toLowerCase();
      return pagina(politicas.filter(p => (!filtro.status || p.status === filtro.status) && (!filtro.category || p.category === filtro.category)
        && (!texto || p.name.toLowerCase().includes(texto))), page);
    },
    async crearPolitica(project, nueva) {
      await espera(); exigirProyecto(project);
      if (politicas.some(p => p.status !== 'RETIRED' && p.name.toLowerCase() === nueva.name.trim().toLowerCase())) throw new ApiError(409, 'CONFLICT');
      const creada: Politica = { ...politica(politicas.length + 10, nueva.name.trim(), nueva.category, 'DRAFT', []), id: crypto.randomUUID(), description: nueva.description ?? '', owner_id: nueva.owner_id, asset_ids: [], revision: 0, created_at: new Date().toISOString(), updated_at: new Date().toISOString() };
      politicas = [...politicas, creada]; registrar('m3.policies.create', 'gobierno.politica');
      return creada;
    },
    async cambiarEstado(project, actual, status) {
      await espera(); exigirProyecto(project);
      const vigente = politicas.find(p => p.id === actual.id);
      if (!vigente) throw new ApiError(404, 'RESOURCE_NOT_FOUND');
      if (vigente.revision !== actual.revision) throw new ApiError(412, 'PRECONDITION_FAILED');
      const cambiada = { ...vigente, status, revision: vigente.revision + 1, updated_at: new Date().toISOString() };
      politicas = politicas.map(p => p.id === cambiada.id ? cambiada : p); registrar('m3.policies.lifecycle', 'gobierno.politica');
      return cambiada;
    },
    async auditoria(project, filtro, page, signal, tamano) {
      await espera(signal); exigirProyecto(project);
      const accion = filtro.action?.trim();
      const todos = [...eventos, ...previa].sort((a, b) => b.occurred_at.localeCompare(a.occurred_at));
      return pagina(todos.filter(e => (!filtro.outcome || e.outcome === filtro.outcome) && (!accion || e.action === accion)
        && (!filtro.from || e.occurred_at >= filtro.from) && (!filtro.to || e.occurred_at < filtro.to)), page, tamano);
    },
  };
}
