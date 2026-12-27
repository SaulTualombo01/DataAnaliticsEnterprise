import { ApiError } from '@/shared/errors';
import type {
  CambioVersion, Direccion, EntradaCronologia, Evaluacion, Evento, Ficha, GobiernoClient, Grafo, Pagina, Politica, Relacion, ResultadoPolitica,
  Version,
} from './tipos';

// Datos sintéticos con la misma forma que las respuestas reales de M3. No son datos de negocio.
export const DEMO = {
  proyecto: '2f66e241-dd8b-508f-b5e1-85db372e9f2c',
  proyectoNombre: 'Comercio electrónico',
  activo: 'f5671a70-c3d1-58ad-b14d-5ec5501146bc',
  origen: '7c2e1f40-0b8a-4c55-9a1e-3f6d2b8c9e01',
  destino: '9a4d6c21-5e7f-4b3a-8c2d-1e0f9a8b7c62',
  fuente: '3d9b7e52-6a1c-4f08-9b3e-5c7d2a1f8e40',
  tablero: 'b8e1f3a6-2d4c-4e7b-a9f0-6c5d3b2a1e97',
  responsable: '4b2a91e7-3c6d-4f8e-a1b2-c3d4e5f60718',
  actor: '00000000-0000-4000-8000-000000000001',
} as const;

const PARTICIPANTES: readonly string[] = [DEMO.responsable, DEMO.actor];
const CATALOGO: readonly string[] = [DEMO.activo, DEMO.origen, DEMO.destino, DEMO.fuente, DEMO.tablero];
const T0 = Date.parse('2026-12-01T15:00:00Z');
const hace = (minutos: number) => new Date(T0 - minutos * 60_000).toISOString();
const uuid = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
const PAGINA = 25;
const espera = (signal?: AbortSignal) => new Promise<void>((resolver, rechazar) => {
  const t = setTimeout(resolver, 450);
  signal?.addEventListener('abort', () => { clearTimeout(t); rechazar(new DOMException('Aborted', 'AbortError')); });
});
/** JSON canónico como RepresentacionCanonica del backend: claves ordenadas y sin espacios. */
const canonico = (v: unknown): string => v === null || typeof v !== 'object' ? JSON.stringify(v ?? null)
  : Array.isArray(v) ? `[${v.map(canonico).join(',')}]`
  : `{${Object.keys(v).sort().map(k => `${JSON.stringify(k)}:${canonico((v as Record<string, unknown>)[k])}`).join(',')}}`;
const huella = (texto: string) => {
  let h = 0x811c9dc5;
  for (const c of texto) h = Math.imul(h ^ c.charCodeAt(0), 0x01000193) >>> 0;
  return h.toString(16).padStart(8, '0').repeat(8);
};
const estadoPolitica = (p: Politica) => ({
  name: p.name, description: p.description, category: p.category, owner_id: p.owner_id, status: p.status, asset_ids: [...p.asset_ids].sort(),
  rules: [...p.rules].sort((a, b) => a.type.localeCompare(b.type) || (a.parameter ?? '').localeCompare(b.parameter ?? '')),
});
const estadoFicha = (f: Ficha) => ({ owner_id: f.owner_id, classification: f.classification });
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
  const relacion = (n: number, origen: string, destino: string, type: Relacion['type'], description: string, minutos: number): Relacion => ({
    id: uuid(600 + n), project_id: DEMO.proyecto, origin_asset_id: origen, target_asset_id: destino, type, description, status: 'ACTIVE',
    current_version_id: uuid(700 + n), created_at: hace(minutos), created_by: DEMO.actor, retired_at: null, retired_by: null,
  });
  let relaciones: Relacion[] = [
    relacion(3, DEMO.fuente, DEMO.origen, 'COPIA', 'Réplica diaria del sistema de ventas', 1700),
    relacion(4, DEMO.destino, DEMO.tablero, 'AGREGA', 'Tablero mensual de ventas', 1500),
    { id: uuid(601), project_id: DEMO.proyecto, origin_asset_id: DEMO.origen, target_asset_id: DEMO.activo, type: 'TRANSFORMA', description: 'Limpieza de pedidos', status: 'ACTIVE', current_version_id: uuid(701), created_at: hace(1600), created_by: DEMO.actor, retired_at: null, retired_by: null },
    { id: uuid(602), project_id: DEMO.proyecto, origin_asset_id: DEMO.activo, target_asset_id: DEMO.destino, type: 'ALIMENTA', description: 'KPI de ticket promedio', status: 'ACTIVE', current_version_id: uuid(702), created_at: hace(1550), created_by: DEMO.actor, retired_at: null, retired_by: null },
  ];
  let ultima: Evaluacion | null = null;
  const versiones = new Map<string, Version[]>();
  for (const p of politicas) {
    if (p.status === 'ACTIVE') {
      versionar('gobierno.politica', p.id, estadoPolitica({ ...p, status: 'DRAFT', rules: [] }), 'Alta de la política', hace(9000));
      versionar('gobierno.politica', p.id, estadoPolitica({ ...p, status: 'DRAFT' }), 'Regla inicial acordada con el responsable', hace(8000));
    }
    p.current_version_id = versionar('gobierno.politica', p.id, estadoPolitica(p), p.status === 'ACTIVE' ? 'Aprobada por el comité de datos' : 'Alta de la política', hace(7000)).id;
  }
  if (ficha) {
    versionar('gobierno.ficha_activo', DEMO.activo, estadoFicha({ ...ficha, classification: 'INTERNA' }), 'Alta de la ficha', hace(600));
    ficha.current_version_id = versionar('gobierno.ficha_activo', DEMO.activo, estadoFicha(ficha), 'Contiene datos de clientes', hace(20)).id;
  }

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

  function vigente(project: string, actual: Politica) {
    exigirProyecto(project);
    const p = politicas.find(x => x.id === actual.id);
    if (!p) throw new ApiError(404, 'RESOURCE_NOT_FOUND');
    if (p.revision !== actual.revision) throw new ApiError(412, 'PRECONDITION_FAILED');
    return p;
  }
  function editable(project: string, actual: Politica) {
    const p = vigente(project, actual);
    if (p.status === 'RETIRED') throw new ApiError(409, 'CONFLICT');
    return p;
  }
  function guardarPolitica(p: Politica, cambio: Partial<Politica>, action: string, reason: string) {
    const nueva: Politica = { ...p, ...cambio, revision: p.revision + 1, updated_at: new Date().toISOString() };
    nueva.current_version_id = versionar('gobierno.politica', nueva.id, estadoPolitica(nueva), reason).id;
    politicas = politicas.map(x => x.id === nueva.id ? nueva : x); registrar(action, 'gobierno.politica');
    return nueva;
  }
  function versionar(tipo: string, recurso: string, estado: object, reason: string, created_at = new Date().toISOString()): Version {
    const clave = `${tipo}:${recurso}`;
    const lista = versiones.get(clave) ?? [];
    const state = canonico(estado);
    if (lista[0]?.state === state) return lista[0];
    const v: Version = {
      id: crypto.randomUUID(), project_id: DEMO.proyecto, resource_type: tipo, resource_id: recurso, number: (lista[0]?.number ?? 0) + 1,
      previous_version_id: lista[0]?.id ?? null, created_at, actor_type: 'USER', actor_id: DEMO.actor, reason, representation_version: 1,
      state, content_hash: huella(state), audit_event_id: null,
    };
    versiones.set(clave, [v, ...lista]);
    return v;
  }

  /** Recorrido por anchura sobre relaciones vigentes, como RecorridoLinaje. */
  function grafo(asset: string, direction: Direccion, depth: number): Grafo {
    const vigentes = relaciones.filter(x => x.status === 'ACTIVE');
    const nodos = new Map<string, number>([[asset, 0]]);
    const usadas = new Set<Relacion>();
    const recorrer = (signo: 1 | -1) => {
      let frontera = [asset];
      for (let d = 1; d <= depth && frontera.length; d++) {
        const siguiente: string[] = [];
        for (const n of frontera) for (const x of vigentes) {
          const [desde, hacia] = signo > 0 ? [x.origin_asset_id, x.target_asset_id] : [x.target_asset_id, x.origin_asset_id];
          if (desde !== n) continue;
          usadas.add(x);
          if (!nodos.has(hacia)) { nodos.set(hacia, signo * d); siguiente.push(hacia); }
        }
        frontera = siguiente;
      }
    };
    if (direction !== 'DESTINOS') recorrer(-1);
    if (direction !== 'ORIGENES') recorrer(1);
    return { asset_id: asset, direction, depth, truncated: false, nodes: [...nodos].map(([asset_id, distance]) => ({ asset_id, distance })), relations: [...usadas] };
  }
  const alcanza = (desde: string, hasta: string) => grafo(desde, 'DESTINOS', CATALOGO.length).nodes.some(n => n.asset_id === hasta);
  const estadoRelacion = (x: Relacion) => ({ origin_asset_id: x.origin_asset_id, target_asset_id: x.target_asset_id, type: x.type, description: x.description, status: x.status });

  return {
    async resumen(project, asset, signal) {
      await espera(signal); exigirActivo(project, asset);
      return {
        project_id: project, asset_id: asset, governance_profile: ficha,
        policies: politicas.filter(p => p.asset_ids.includes(asset)).map(p => ({ policy: p, applicable: p.status === 'ACTIVE' })),
        latest_compliance: ultima, direct_lineage: grafo(asset, 'AMBOS', 1), unauthorized_sections: [],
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
      if (datos.owner_id && !PARTICIPANTES.includes(datos.owner_id)) throw new ApiError(422, 'VALIDATION_ERROR');
      ficha = { project_id: project, asset_id: asset, owner_id: datos.owner_id, classification: datos.classification, revision: (ficha?.revision ?? -1) + 1, current_version_id: '', updated_at: new Date().toISOString(), updated_by: DEMO.actor };
      ficha.current_version_id = versionar('gobierno.ficha_activo', asset, estadoFicha(ficha), datos.reason).id;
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
      creada.current_version_id = versionar('gobierno.politica', creada.id, estadoPolitica(creada), 'Alta de la política').id;
      politicas = [...politicas, creada]; registrar('m3.policies.create', 'gobierno.politica');
      return creada;
    },
    async cambiarEstado(project, actual, status, reason) {
      await espera();
      const p = vigente(project, actual);
      return p.status === status ? p : guardarPolitica(p, { status }, 'm3.policies.lifecycle', reason);
    },
    async editarPolitica(project, actual, cambios) {
      await espera();
      const p = editable(project, actual);
      const name = cambios.name?.trim() ?? p.name;
      if (name.toLowerCase() !== p.name.toLowerCase() && politicas.some(o => o.id !== p.id && o.status !== 'RETIRED' && o.name.toLowerCase() === name.toLowerCase())) throw new ApiError(409, 'CONFLICT');
      if (cambios.owner_id !== undefined && cambios.owner_id !== p.owner_id && !PARTICIPANTES.includes(cambios.owner_id)) throw new ApiError(422, 'VALIDATION_ERROR');
      const nueva = { name, description: cambios.description === undefined ? p.description : cambios.description ?? '', category: cambios.category ?? p.category, owner_id: cambios.owner_id ?? p.owner_id };
      const igual = nueva.name === p.name && nueva.description === p.description && nueva.category === p.category && nueva.owner_id === p.owner_id;
      return igual ? p : guardarPolitica(p, nueva, 'm3.policies.update', cambios.reason);
    },
    async agregarRegla(project, actual, regla) {
      await espera();
      const p = editable(project, actual);
      if ((regla.type === 'CLASIFICACION_MINIMA') !== (regla.parameter !== null)) throw new ApiError(422, 'VALIDATION_ERROR');
      if (p.rules.some(r => r.type === regla.type && r.parameter === regla.parameter)) return p;
      return guardarPolitica(p, { rules: [...p.rules, { id: crypto.randomUUID(), type: regla.type, parameter: regla.parameter }] }, 'm3.policies.rules.add', regla.reason);
    },
    async quitarRegla(project, actual, ruleId, reason) {
      await espera();
      const p = editable(project, actual);
      if (!p.rules.some(r => r.id === ruleId)) throw new ApiError(404, 'RESOURCE_NOT_FOUND');
      return guardarPolitica(p, { rules: p.rules.filter(r => r.id !== ruleId) }, 'm3.policies.rules.remove', reason);
    },
    async asociarActivo(project, actual, asset, reason) {
      await espera();
      const p = editable(project, actual);
      if (p.asset_ids.includes(asset)) return p;
      if (!CATALOGO.includes(asset)) throw new ApiError(404, 'RESOURCE_NOT_FOUND');
      return guardarPolitica(p, { asset_ids: [...p.asset_ids, asset] }, 'm3.policies.assets.add', reason);
    },
    async retirarActivo(project, actual, asset, reason) {
      await espera();
      const p = editable(project, actual);
      return p.asset_ids.includes(asset) ? guardarPolitica(p, { asset_ids: p.asset_ids.filter(a => a !== asset) }, 'm3.policies.assets.remove', reason) : p;
    },
    async linaje(project, asset, direccion, profundidad, signal) {
      await espera(signal); exigirProyecto(project);
      return grafo(asset, direccion, profundidad);
    },
    async registrarRelacion(project, nueva) {
      await espera(); exigirProyecto(project);
      const [origen, destino] = [nueva.origin_asset_id.toLowerCase(), nueva.target_asset_id.toLowerCase()];
      if (origen === destino) throw new ApiError(422, 'VALIDATION_ERROR');
      if (!CATALOGO.includes(origen) || !CATALOGO.includes(destino)) throw new ApiError(404, 'RESOURCE_NOT_FOUND');
      const igual = relaciones.find(x => x.status === 'ACTIVE' && x.origin_asset_id === origen && x.target_asset_id === destino && x.type === nueva.type);
      if (igual) return igual;
      if (alcanza(destino, origen)) throw new ApiError(409, 'CONFLICT');
      const creada: Relacion = {
        id: crypto.randomUUID(), project_id: project, origin_asset_id: origen, target_asset_id: destino, type: nueva.type,
        description: nueva.description?.trim() ?? '', status: 'ACTIVE', current_version_id: '', created_at: new Date().toISOString(),
        created_by: DEMO.actor, retired_at: null, retired_by: null,
      };
      creada.current_version_id = versionar('gobierno.relacion_linaje', creada.id, estadoRelacion(creada), nueva.reason).id;
      relaciones = [...relaciones, creada]; registrar('m3.lineage.create', 'gobierno.relacion_linaje');
      return creada;
    },
    async retirarRelacion(project, idRelacion, reason) {
      await espera(); exigirProyecto(project);
      const actual = relaciones.find(x => x.id === idRelacion);
      if (!actual) throw new ApiError(404, 'RESOURCE_NOT_FOUND');
      if (actual.status === 'RETIRED') return actual;
      const retirada: Relacion = { ...actual, status: 'RETIRED', retired_at: new Date().toISOString(), retired_by: DEMO.actor };
      retirada.current_version_id = versionar('gobierno.relacion_linaje', actual.id, estadoRelacion(retirada), reason).id;
      relaciones = relaciones.map(x => x.id === actual.id ? retirada : x); registrar('m3.lineage.retire', 'gobierno.relacion_linaje');
      return retirada;
    },
    async versiones(project, tipo, recurso, page, signal) {
      await espera(signal); exigirProyecto(project);
      const lista = versiones.get(`${tipo}:${recurso}`);
      if (!lista) throw new ApiError(404, 'RESOURCE_NOT_FOUND');
      return pagina(lista, page);
    },
    async compararVersiones(project, tipo, recurso, desde, hasta, signal) {
      await espera(signal); exigirProyecto(project);
      const lista = versiones.get(`${tipo}:${recurso}`) ?? [];
      const from = lista.find(v => v.id === desde);
      const to = lista.find(v => v.id === hasta);
      if (!from || !to) throw new ApiError(404, 'RESOURCE_NOT_FOUND');
      const a = JSON.parse(from.state) as Record<string, unknown>;
      const b = JSON.parse(to.state) as Record<string, unknown>;
      const changes: CambioVersion[] = [...new Set([...Object.keys(a), ...Object.keys(b)])].sort().flatMap(field => {
        const antes = field in a ? canonico(a[field]) : null;
        const despues = field in b ? canonico(b[field]) : null;
        if (antes === despues) return [];
        return [{ field, change_type: antes === null ? 'AGREGADO' : despues === null ? 'ELIMINADO' : 'MODIFICADO', old_value: antes, new_value: despues }];
      });
      return { from, to, changes };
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
