import type { Categoria, Clasificacion, EstadoCumplimiento, EstadoPolitica, ResultadoEvento, TipoRegla } from './tipos';

export type Tono = 'exito' | 'alerta' | 'peligro' | 'neutro' | 'info';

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
};

const fechaHora = new Intl.DateTimeFormat('es-EC', { dateStyle: 'short', timeStyle: 'short' });
export const formatoFecha = (iso: string) => fechaHora.format(new Date(iso));
export const corto = (id: string | null) => (id ? id.slice(0, 8) : '—');
