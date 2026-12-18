import type { Categoria, Clasificacion, EstadoCumplimiento, EstadoPolitica, ResultadoEvento } from './tipos';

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
export const MOTIVO: Record<string, string> = {
  CUMPLE: 'Cumple la regla', SIN_FICHA: 'El activo no tiene ficha de gobierno', FALTA_RESPONSABLE: 'Falta el responsable',
  FALTA_CLASIFICACION: 'Falta la clasificación', CLASIFICACION_INSUFICIENTE: 'La clasificación es menor que la exigida',
  CALIDAD_NO_APROBADA: 'M2 no aprobó la calidad', CALIDAD_SIN_EVALUAR: 'M2 aún no evaluó la calidad', SIN_REGLAS: 'La política no tiene reglas',
};

/** Etiquetas legibles de las acciones más frecuentes; el resto se muestra con su código. */
export const ACCIONES: Record<string, string> = {
  'm3.policies.create': 'Política creada', 'm3.policies.update': 'Política modificada', 'm3.policies.lifecycle': 'Estado de política cambiado',
  'm3.policies.assets.manage': 'Activos de una política cambiados', 'm3.policies.rules.manage': 'Reglas de una política cambiadas',
  'm3.asset_profiles.update': 'Ficha de gobierno actualizada', 'm3.compliance.evaluate': 'Cumplimiento evaluado',
  'm3.lineage.create': 'Relación de linaje registrada', 'm3.lineage.retire': 'Relación de linaje retirada',
  'm1.assets.register': 'Activo registrado en el catálogo', 'm1.discovery.complete': 'Descubrimiento del catálogo',
  'auth.login': 'Inicio de sesión',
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
