import type {Asset} from './api';

export const columnTypes = {TEXT:'Texto', NUMBER:'Número', EMAIL:'Correo', DATE:'Fecha/hora ISO con zona'} as const;
export type ColumnType = keyof typeof columnTypes;
export const maxFields = (kind: string) => ['REQUIRED','UNIQUE_KEY'].includes(kind) ? 20 : kind === 'FIELD_EQUALS' ? 2 : 1;
export const ruleTypes = (asset: Asset) => asset.scope?.rule_column_types ?? asset.scope?.column_types;
export function fieldType(field: string, types?: Record<string,string>): ColumnType {
    const declared = types?.[field] ?? 'TEXT';
    return declared in columnTypes ? declared as ColumnType : 'TEXT';
}
function namedType(field: string): ColumnType {
    const name = field.normalize('NFD').replace(/[\u0300-\u036f]/g,'').toLowerCase().replace(/[^a-z0-9]+/g,'_');
    if (/(^|_)(correo|email|e_mail|mail)(_|$)/.test(name)) return 'EMAIL';
    if (/(^|_)(fecha|date|timestamp|actualizado)(_|$)/.test(name) || /^(created|updated)_at$/.test(name)) return 'DATE';
    if (/^(edad|age)(_|$)/.test(name)) return 'NUMBER';
    return 'TEXT';
}
export function fieldIssue(asset: Asset, kind: string, field: string, selected: string[]): string | undefined {
    const type = fieldType(field, ruleTypes(asset));
    const expected = ({NUMBER_RANGE:'NUMBER', EMAIL:'EMAIL', WITHIN_AGE:'DATE'} as Record<string,string>)[kind];
    if (expected && type !== expected) return `Requiere ${columnTypes[expected as ColumnType]}. Revisa los tipos al importar el CSV.`;
    if (kind === 'FIELD_EQUALS' && selected.length && type !== fieldType(selected[0], ruleTypes(asset))) return 'Selecciona campos del mismo tipo.';
}
export function validateFields(asset: Asset, kind: string, fields: string[]) {
    const minimum = kind === 'FIELD_EQUALS' ? 2 : 1;
    if (fields.length < minimum || fields.length > maxFields(kind) || new Set(fields).size !== fields.length || fields.some(f => !asset.fields.includes(f)))
        throw new Error(kind === 'FIELD_EQUALS' ? 'Selecciona exactamente dos campos.' : `Selecciona entre 1 y ${maxFields(kind)} campos.`);
    for (const field of fields) {
        const issue = fieldIssue(asset,kind,field,fields);
        if (issue) throw new Error(issue);
    }
}
// La demo usa la misma sugerencia conservadora; la importación real la calcula el backend.
export function suggestTypes(headers: string[], rows: string[][]): Record<string,ColumnType> {
    return Object.fromEntries(headers.map((field,index) => {
        let type = namedType(field);
        const values = rows.map(row=>row[index]).filter(value=>value.trim());
        const name = field.normalize('NFD').replace(/[\u0300-\u036f]/g,'').toLowerCase().replace(/[^a-z0-9]+/g,'_');
        const identifier = /(^|_)(id|codigo|code|cedula|telefono|phone|postal)(_|$)/.test(name) || values.some(v=>/^[+-]?0[0-9]+$/.test(v));
        const majority = (matches: (value:string)=>boolean) => values.length > 0 && values.filter(matches).length * 5 >= values.length * 4;
        if (type === 'TEXT') {
            if (majority(v=>v.includes('@'))) type = 'EMAIL';
            else if (majority(v=>/^\d{4}-\d{2}-\d{2}T.+(?:Z|[+-]\d{2}:\d{2})$/.test(v) && Number.isFinite(Date.parse(v)))) type = 'DATE';
            else if (!identifier && majority(v=>/^[+-]?(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)(?:[eE][+-]?[0-9]{1,3})?$/.test(v))) type = 'NUMBER';
        }
        return [field,type];
    }));
}
