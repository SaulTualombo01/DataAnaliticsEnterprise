import type {
  Categoria, Clasificacion, Direccion, EstadoCumplimiento, EstadoPolitica, Regla, ResultadoEvento, TipoCambio, TipoRegla, TipoRelacion,
} from './tipos';

export type Tono = 'exito' | 'alerta' | 'peligro' | 'neutro' | 'info';

/** Color sólido de puntos y tramos según el estado; siempre va junto a su texto. */
export const COLOR_PUNTO: Record<Tono, string> = { exito: 'bg-success', alerta: 'bg-chart-2', peligro: 'bg-destructive', neutro: 'bg-input', info: 'bg-info' };

export const CUMPLIMIENTO: Record<EstadoCumplimiento, { texto: string; tono: Tono }> = {
  COMPLIANT: { texto: 'Cumple', tono: 'exito' },
  NON_COMPLIANT: { texto: 'No cumple', tono: 'peligro' },
  INDETERMINATE: { texto: 'Indeterminado', tono: 'alerta' },
  NOT_APPLICABLE: { texto: 'No aplica', tono: 'neutro' },
};
export const ESTADO_POLITICA: Record<EstadoPolitica, { texto: string; tono: Tono }> = {
  DRAFT: { texto: 'Borrador', tono: 'neutro' },
  ACTIVE: { texto: 'Activa', tono: 'exito' },
  INACTIVE: { texto: 'Inactiva', tono: 'alerta' },
  RETIRED: { texto: 'Retirada', tono: 'neutro' },
};
export const RESULTADO: Record<ResultadoEvento, { texto: string; tono: Tono }> = {
  SUCCESS: { texto: 'Correcto', tono: 'exito' },
  FAILURE: { texto: 'Fallido', tono: 'peligro' },
  DENIED: { texto: 'Denegado', tono: 'alerta' },
};
export const CATEGORIA: Record<Categoria, string> = {
  CLASIFICACION: 'Clasificación', PRIVACIDAD: 'Privacidad', RETENCION: 'Retención', CALIDAD: 'Calidad', ACCESO: 'Acceso', OTRA: 'Otra',
};
export const CLASIFICACION: Record<Clasificacion, string> = {
  PUBLICA: 'Pública', INTERNA: 'Interna', CONFIDENCIAL: 'Confidencial', RESTRINGIDA: 'Restringida',
};
export const REGLA: Record<TipoRegla, { texto: string; ayuda: string }> = {
  REQUIERE_RESPONSABLE: { texto: 'Exige un responsable', ayuda: 'El activo debe tener un responsable en su ficha.' },
  REQUIERE_CLASIFICACION: { texto: 'Exige una clasificación', ayuda: 'El activo debe tener cualquier clasificación.' },
  CLASIFICACION_MINIMA: { texto: 'Clasificación mínima', ayuda: 'El activo debe tener al menos el nivel elegido.' },
  CALIDAD_APROBADA: { texto: 'Calidad aprobada', ayuda: 'M2 debe haber aprobado la calidad del activo.' },
};
const textoDe = <T extends string>(mapa: Record<T, string>, valor: unknown) => (mapa as Partial<Record<string, string>>)[String(valor)] ?? String(valor);

export const textoRegla = (r: Pick<Regla, 'type' | 'parameter'>) => {
  const tipo = (REGLA as Partial<Record<string, { texto: string }>>)[r.type]?.texto ?? r.type;
  return r.parameter ? `${tipo}: ${textoDe(CLASIFICACION, r.parameter)}` : tipo;
};

export const RELACION: Record<TipoRelacion, { texto: string; ayuda: string }> = {
  COPIA: { texto: 'Copia', ayuda: 'El destino es una copia del origen' },
  TRANSFORMA: { texto: 'Transforma', ayuda: 'El destino resulta de transformar el origen' },
  AGREGA: { texto: 'Agrega', ayuda: 'El destino resume o agrupa datos del origen' },
  ALIMENTA: { texto: 'Alimenta', ayuda: 'El origen se usa para calcular el destino' },
};
export const DIRECCION: Record<Direccion, string> = { AMBOS: 'Orígenes y destinos', ORIGENES: 'Solo orígenes', DESTINOS: 'Solo destinos' };

export const CAMBIO: Record<TipoCambio, { texto: string; tono: Tono }> = {
  AGREGADO: { texto: 'Agregado', tono: 'exito' }, ELIMINADO: { texto: 'Eliminado', tono: 'peligro' }, MODIFICADO: { texto: 'Modificado', tono: 'info' },
};
/** Campos del estado versionado de políticas (ReglasPolitica.estadoVersionable) y fichas. */
export const CAMPO: Record<string, string> = {
  name: 'Nombre', description: 'Descripción', category: 'Categoría', owner_id: 'Responsable', status: 'Estado',
  asset_ids: 'Activos', rules: 'Reglas', classification: 'Clasificación',
};

/** Convierte un valor en JSON canónico de una versión en texto legible; si no lo reconoce, lo deja tal cual. */
export function valorVersion(campo: string, json: string | null): string {
  if (json === null) return '—';
  let v: unknown;
  try { v = JSON.parse(json); } catch { return json; }
  if (v === null || v === '') return 'Sin definir';
  if (campo === 'category') return textoDe(CATEGORIA, v);
  if (campo === 'classification') return textoDe(CLASIFICACION, v);
  if (campo === 'status') return (ESTADO_POLITICA as Partial<Record<string, { texto: string }>>)[String(v)]?.texto ?? String(v);
  if (campo === 'rules' && Array.isArray(v)) return v.length ? v.map(r => textoRegla({ type: String(r?.type), parameter: r?.parameter ?? null })).join('; ') : 'Sin reglas';
  if (campo === 'asset_ids' && Array.isArray(v)) return v.length ? v.map(String).join(', ') : 'Ninguno';
  return typeof v === 'string' ? v : JSON.stringify(v);
}

export const MOTIVO: Record<string, string> = {
  CUMPLE: 'Cumple la regla', SIN_FICHA: 'El activo no tiene ficha de gobierno', FALTA_RESPONSABLE: 'Falta el responsable',
  FALTA_CLASIFICACION: 'Falta la clasificación', CLASIFICACION_INSUFICIENTE: 'La clasificación es menor que la exigida',
  CALIDAD_NO_APROBADA: 'M2 no aprobó la calidad', CALIDAD_SIN_EVALUAR: 'M2 aún no evaluó la calidad', SIN_REGLAS: 'La política no tiene reglas',
};

/** Etiquetas legibles de las acciones más frecuentes; el resto se muestra con su código. */
export const ACCIONES: Record<string, string> = {
  'm3.policies.create': 'Política creada', 'm3.policies.update': 'Política modificada', 'm3.policies.lifecycle': 'Estado de política cambiado',
  'm3.policies.assets.add': 'Activo asociado a una política', 'm3.policies.assets.remove': 'Activo retirado de una política',
  'm3.policies.rules.add': 'Regla agregada a una política', 'm3.policies.rules.remove': 'Regla quitada de una política',
  'm3.asset_profiles.update': 'Ficha de gobierno actualizada', 'm3.compliance.evaluate': 'Cumplimiento evaluado',
  'm3.lineage.create': 'Relación de linaje registrada', 'm3.lineage.retire': 'Relación de linaje retirada',
  'm1.assets.register': 'Activo registrado en el catálogo', 'm1.discovery.complete': 'Descubrimiento del catálogo',
  'auth.login': 'Inicio de sesión',
  'tc.organization.create': 'Empresa creada', 'tc.company_administrator.assign': 'Administrador de empresa asignado',
  'tc.company_administrator.revoke': 'Administrador de empresa revocado', 'tc.company_membership.revoke': 'Pertenencia a la empresa retirada',
  'tc.company_membership.reactivate': 'Pertenencia a la empresa reactivada', 'tc.invitation.create': 'Invitación emitida',
  'tc.invitation.accept': 'Invitación aceptada', 'tc.invitation.revoke': 'Invitación revocada',
  'tc.project.create': 'Proyecto creado', 'tc.project.update': 'Proyecto modificado', 'tc.project.archive': 'Proyecto archivado',
  'tc.project.reactivate': 'Proyecto reactivado', 'tc.project_membership.assign': 'Participante incorporado al proyecto',
  'tc.project_membership.revoke': 'Participante retirado del proyecto', 'tc.project_membership.reactivate': 'Participante reactivado en el proyecto',
  'tc.functional_role.assign': 'Función asignada en el proyecto', 'tc.functional_role.revoke': 'Función revocada en el proyecto',
  'tc.user.update': 'Cuenta modificada', 'tc.user.deactivate': 'Cuenta desactivada',
};

const diaYMes = new Intl.DateTimeFormat('es-EC', { weekday: 'long', day: 'numeric', month: 'long' });
const hora = new Intl.DateTimeFormat('es-EC', { timeStyle: 'short' });
/** Día local como AAAA-MM-DD: sirve de clave, se ordena como texto y es el formato del control de fecha. */
export const claveDia = (f: Date) => `${f.getFullYear()}-${String(f.getMonth() + 1).padStart(2, '0')}-${String(f.getDate()).padStart(2, '0')}`;
export const fechaDeClave = (clave: string) => new Date(`${clave}T00:00:00`);
export const diaLargo = (clave: string) => diaYMes.format(fechaDeClave(clave));
export const formatoHora = (iso: string) => hora.format(new Date(iso));
export const plural = (n: number, palabra: string) => `${n} ${palabra}${n === 1 ? '' : 's'}`;

const fechaHora = new Intl.DateTimeFormat('es-EC', { dateStyle: 'short', timeStyle: 'short' });
export const formatoFecha = (iso: string) => fechaHora.format(new Date(iso));
export const corto = (id: string | null) => (id ? id.slice(0, 8) : '—');
