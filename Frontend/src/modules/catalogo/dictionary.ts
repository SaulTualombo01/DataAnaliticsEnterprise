import type { Asset, Field, FieldKey } from '../../shared/contracts';

const UNKNOWN = 'No determinado';
const SOURCES: Record<string, string> = { postgresql: 'PostgreSQL', mysql: 'MySQL', csv: 'Archivo CSV', json: 'Archivo JSON', rest: 'API REST' };
const ASSET_STATUS: Record<string, string> = { active: 'Activo', missing: 'Ausente en el origen', retired: 'Retirado' };
const KEYS: Record<string, string> = { primary_key: 'Clave primaria', unique: 'Única', foreign_key: 'Clave foránea' };
const dates = new Intl.DateTimeFormat('es-EC', { dateStyle: 'medium', timeStyle: 'short' });

export const inferred = (asset: Asset) => asset.structure_origin === 'inferred';
export const sourceLabel = (asset: Asset) => SOURCES[asset.source_type] ?? asset.source_type;
export const statusLabel = (asset: Asset) => ASSET_STATUS[asset.status] ?? asset.status;
export const dateLabel = (value: string) => dates.format(new Date(value));

export function locationLabel(asset: Asset) {
  const { namespace, object_path: path } = asset.origin;
  if (asset.kind === 'table') return `${namespace ?? 'Sin esquema'} / ${path ?? asset.name}`;
  const pointer = asset.kind === 'json_collection' ? path?.split('#')[1] : undefined;
  return pointer ? `${sourceLabel(asset)} · colección ${pointer}` : sourceLabel(asset);
}

export function typeLabel({ native_type: native, logical_type: logical }: Field) {
  if (native?.startsWith('json:') && ['array', 'mixed'].includes(logical)) return native.slice(5);
  const type = native === 'csv:text' || native?.startsWith('json:') ? logical : native || logical;
  return !type || type === 'unknown' ? UNKNOWN : type;
}

/** En una estructura inferida, "sin nulos" solo describe los datos analizados. */
export function nullableLabel(field: Field, isInferred: boolean) {
  if (field.nullable === null) return UNKNOWN;
  if (field.nullable) return 'Sí';
  return isInferred ? 'Sin nulos en lo analizado' : 'No';
}

export function keyLabel(key: FieldKey) {
  const label = KEYS[key.kind] ?? key.kind;
  const part = key.size > 1 ? ` (${key.position} de ${key.size})` : '';
  if (!key.target) return label + part;
  const { namespace, name, field_name: field, resolution } = key.target;
  const note = resolution === 'not_accessible' ? ', sin acceso al destino' : resolution === 'unresolved' ? ', destino sin catalogar' : '';
  return `${label}${part} → ${namespace}.${name}${field ? `.${field}` : ''}${note}`;
}
