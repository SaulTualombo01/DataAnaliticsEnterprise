import { ApiError } from '../../shared/errors';
import type { DemoScenario } from '../../shared/contracts';
import type { Asset, Envelope, Evaluation, EvaluationReport, Incident, InputMetadata, QualityTransport, Rule, Version } from './api';
import {columnTypes, fieldType, suggestTypes, validateFields} from './ruleFields';
type Row = Record<string, string | number>;
type Input = Asset & InputMetadata & {
    rows: Row[];
    lines: number[];
    fingerprint: string;
};
type DemoRule = Rule & {
    asset_id: string;
    versions: Version[];
};
type DemoIncident = Incident & {
    values: Row;
    events: {
        id: string;
        to_status: string;
        comment: string | null;
        created_at: string;
    }[];
};
type State = {
    inputs: Input[];
    rules: DemoRule[];
    reports: EvaluationReport[];
    incidents: DemoIncident[];
    keys: Map<string, {
        body: string;
        id: string;
    }>;
};
// Exclusivo de demo: memoria de esta pestaña, sin CSV ni evidencias en localStorage.
const projects = new Map<string, State>();
export function parseDemoCsv(text: string, separator = 'AUTO') {
    text = text.replace(/^\uFEFF/, '');
    if (!text || text.includes('\0'))
        throw new Error('Selecciona un CSV UTF-8 válido.');
    let delimiter = ({ COMMA: ',', SEMICOLON: ';', TAB: '\t' } as Record<string, string>)[separator];
    if (separator === 'AUTO') {
        const counts = new Map([[',', 0], [';', 0], ['\t', 0]]);
        let quoted = false;
        for (let i = 0; i < text.length; i++) {
            if (text[i] === '"') {
                if (quoted && text[i + 1] === '"')
                    i++;
                else
                    quoted = !quoted;
            }
            else if (!quoted) {
                if ('\r\n'.includes(text[i]))
                    break;
                if (counts.has(text[i]))
                    counts.set(text[i], counts.get(text[i])! + 1);
            }
        }
        const entries = [...counts].sort((a, b) => b[1] - a[1]);
        if (entries[0][1] && entries[0][1] === entries[1][1])
            throw new Error('Selecciona el separador del archivo.');
        delimiter = entries[0][0];
    }
    if (!delimiter)
        throw new Error('Separador no válido.');
    const records: string[][] = [], lines: number[] = [];
    let row: string[] = [], cell = '', quoted = false, closed = false, line = 1, start = 1, touched = false;
    const finish = () => { row.push(cell); records.push(row); lines.push(start); row = []; cell = ''; closed = false; touched = false; if (records.length > 10001)
        throw new Error('Máximo 10.000 filas de datos.'); };
    for (let i = 0; i < text.length; i++) {
        let c = text[i];
        const newline = c === '\r' && text[i + 1] === '\n' ? '\r\n' : c;
        if (c === '\r') {
            if (text[i + 1] === '\n')
                i++;
            c = '\n';
        }
        if (quoted) {
            if (c === '"') {
                if (text[i + 1] === '"') {
                    cell += '"';
                    i++;
                }
                else {
                    quoted = false;
                    closed = true;
                }
            }
            else
                cell += c === '\n' ? newline : c;
        }
        else if (c === delimiter) {
            row.push(cell);
            cell = '';
            closed = false;
            touched = true;
        }
        else if (c === '\n') {
            finish();
            start = line + 1;
        }
        else if (c === '"' && !cell && !closed) {
            quoted = true;
            touched = true;
        }
        else {
            if (closed || c === '"')
                throw new Error(`Comillas inválidas en fila ${line}.`);
            cell += c;
            touched = true;
        }
        if (c === '\n')
            line++;
    }
    if (quoted)
        throw new Error('Hay comillas sin cerrar.');
    if (touched || row.length || cell || closed)
        finish();
    const headers = records.shift() ?? [];
    lines.shift();
    if (!headers.length || headers.length > 128 || new Set(headers).size !== headers.length || headers.some(h => !h.trim() || h.length > 128 || Array.from(h).some(c => c.charCodeAt(0) < 32 || c.charCodeAt(0) === 127)))
        throw new Error('Revisa los encabezados: deben ser únicos y no vacíos.');
    if (records.some(r => r.length !== headers.length))
        throw new Error('Todas las filas deben tener el mismo número de columnas que el encabezado.');
    return { headers, records, lines };
}
function publicInput(input: Input): Asset & InputMetadata {
    const { rows, lines, fingerprint, ...publicFields } = input;
    void rows;
    void lines;
    void fingerprint;
    return publicFields;
}
function validateVersion(value: unknown, input: Input, number: number, inputs: Input[]): Version {
    const version = structuredClone(value) as Version;
    const d = version.definition;
    const dimension: Record<string, string> = { REQUIRED: 'COMPLETENESS', UNIQUE_KEY: 'UNIQUENESS', EMAIL: 'VALIDITY', NUMBER_RANGE: 'VALIDITY', ALLOWED_VALUES: 'VALIDITY', FIELD_EQUALS: 'CONSISTENCY', REFERENCE_EQUALS: 'ACCURACY', FOREIGN_KEY: 'CONSISTENCY', WITHIN_AGE: 'TIMELINESS' };
    if (!d || dimension[String(d.kind)] !== version.dimension || !Array.isArray(d.fields) || !d.fields.length || d.fields.length > 20 || new Set(d.fields).size !== d.fields.length || d.fields.some(field => !input.fields.includes(String(field))))
        throw new Error('Revisa el tipo y los campos de la regla.');
    validateFields(input,String(d.kind),d.fields as string[]);
    if (version.threshold !== null && (!Number.isFinite(version.threshold) || version.threshold < 0 || version.threshold > 100))
        throw new Error('El umbral debe estar entre 0 y 100.');
    if (d.kind === 'NUMBER_RANGE' && (!Number.isFinite(d.minimum) || !Number.isFinite(d.maximum) || Number(d.minimum) > Number(d.maximum)))
        throw new Error('Revisa el rango numérico.');
    if (d.kind === 'FIELD_EQUALS' && d.fields.length !== 2)
        throw new Error('Selecciona dos campos para comparar.');
    if (d.kind === 'ALLOWED_VALUES' && (!Array.isArray(d.allowed_values) || !d.allowed_values.length || d.allowed_values.length > 200 || d.allowed_values.some(v=>typeof v !== 'string' || !v.trim() || (fieldType(String((d.fields as string[])[0]),input.scope?.column_types) === 'NUMBER' && !Number.isFinite(Number(v))))))
        throw new Error('Revisa los valores permitidos y el tipo de la columna.');
    if (d.kind === 'WITHIN_AGE' && (!Number.isInteger(d.max_age_seconds) || Number(d.max_age_seconds) < 1 || Number(d.max_age_seconds) > 315360000)) throw new Error('Revisa la vigencia temporal.');
    if (['REFERENCE_EQUALS','FOREIGN_KEY'].includes(String(d.kind))) {
        const ref = inputs.find(row=>row.id === d.reference_id);
        const localKey = String(d.reference_key), refField = String(d.reference_field), field = String(d.fields[0]);
        const foreignKey = d.kind === 'FOREIGN_KEY';
        if (!ref || ref.metadata_version_id !== d.reference_version || !input.fields.includes(localKey) || !ref.fields.includes(refField) || (!foreignKey && !ref.fields.includes(localKey))) throw new Error('Revisa los campos y la versión de referencia.');
        if ((foreignKey && field !== localKey) || fieldType(localKey,input.scope?.column_types) !== fieldType(foreignKey ? refField : localKey,ref.scope?.column_types)
            || (!foreignKey && fieldType(field,input.scope?.column_types) !== fieldType(refField,ref.scope?.column_types))) throw new Error('Los campos de referencia deben tener tipos compatibles.');
        if (d.tolerance != null && (!Number.isFinite(d.tolerance) || Number(d.tolerance) < 0 || (Number(d.tolerance) !== 0 && fieldType(field,input.scope?.column_types) !== 'NUMBER'))) throw new Error('La tolerancia requiere campos numéricos.');
    }
    return { ...version, id: crypto.randomUUID(), version_number: number, created_at: new Date().toISOString(), formula_version: 'm2-demo-v1' };
}
function measure(state: State, input: Input, selected: DemoRule[]): EvaluationReport {
    const at = new Date().toISOString(), evaluation: Evaluation = { ...publicInput(input), id: crypto.randomUUID(), revision: 2, asset_id: input.id, state: 'COMPLETED', quality_outcome: 'NOT_ASSESSED', submitted_at: at };
    const versions = selected.map(rule => structuredClone(rule.current_version!));
    const findings: DemoIncident[] = [];
    const results = selected.map((rule, index) => {
        const version = versions[index], d = version.definition, fields = d.fields as string[], kind = String(d.kind);
        const candidate = input.rows.length * (kind === 'REQUIRED' ? fields.length : 1);
        let denominator = 0, numerator = 0;
        const seen = new Set<string>();
        const ref = state.inputs.find(item => item.id === d.reference_id);
        const missing = (value: unknown, blank = true) => value == null || (blank && typeof value === 'string' && !value.trim());
        input.rows.forEach((row, rowIndex) => {
            const checks: {
                field: string;
                ok: boolean | null;
            }[] = [];
            const actual = row[fields[0]];
            if (kind === 'REQUIRED')
                fields.forEach(field => checks.push({ field, ok: !missing(row[field], d.blank_is_missing !== false) }));
            else {
                let ok: boolean | null = null;
                if (kind === 'UNIQUE_KEY') {
                    const key = JSON.stringify(fields.map(field => row[field]));
                    if (!fields.some(field => missing(row[field]))) {
                        ok = !seen.has(key);
                        seen.add(key);
                    }
                }
                if (kind === 'EMAIL')
                    ok = typeof actual === 'string' && actual.length <= 254 && /^[^\s@]+@[^\s@.]+(?:\.[^\s@.]+)+$/.test(actual);
                if (kind === 'NUMBER_RANGE')
                    ok = typeof actual === 'number' && actual >= Number(d.minimum) && actual <= Number(d.maximum);
                if (kind === 'ALLOWED_VALUES')
                    ok = Array.isArray(d.allowed_values) && (typeof actual === 'number' ? d.allowed_values.some(value=>Number(value) === actual) : d.allowed_values.includes(actual));
                if (kind === 'FIELD_EQUALS' && !missing(actual) && !missing(row[fields[1]]))
                    ok = actual === row[fields[1]];
                if (kind === 'WITHIN_AGE') {
                    const time = Date.parse(String(actual)), age = (Date.parse(at) - time) / 1000;
                    if (Number.isFinite(time))
                        ok = age >= 0 && age <= Number(d.max_age_seconds);
                }
                if (['REFERENCE_EQUALS', 'FOREIGN_KEY'].includes(kind) && ref && ref.metadata_version_id === d.reference_version) {
                    const keyField = String(d.reference_key), refField = String(d.reference_field);
                    const target = ref.rows.find(item => String(item[kind === 'FOREIGN_KEY' ? refField : keyField]) === String(row[keyField]));
                    if (!missing(row[keyField]))
                        ok = kind === 'FOREIGN_KEY' ? !!target : target && !missing(target[refField]) && !missing(actual) ? typeof actual === 'number' && typeof target[refField] === 'number' ? Math.abs(actual - Number(target[refField])) <= Number(d.tolerance ?? 0) : actual === target[refField] : null;
                }
                checks.push({ field: fields.join(','), ok });
            }
            checks.forEach(check => {
                if (check.ok !== null)
                    denominator++;
                if (check.ok)
                    numerator++;
                else
                    findings.push({ id: crypto.randomUUID(), asset_id: input.id, evaluation_id: evaluation.id, created_at: at, rule_name: rule.name, dimension: version.dimension,
                        rule_version_id: version.id, field_name: check.field, record_reference: String(input.lines[rowIndex]), problem_code: check.ok === null ? 'NOT_EVALUABLE' : kind === 'REQUIRED' ? 'MISSING_VALUE' : kind === 'UNIQUE_KEY' ? 'DUPLICATE_KEY' : 'RULE_VIOLATION', status: 'OPEN', revision: 0, severity: version.critical ? 'CRITICAL' : 'MEDIUM', values: Object.fromEntries((kind === 'REQUIRED' ? [check.field] : fields).map(field => [field, row[field]])), events: [] });
                if (findings.length > 20000)
                    throw new Error('Demasiadas incidencias en una evaluación. Reduce el alcance.');
            });
        });
        return { id: crypto.randomUUID(), rule_version_id: version.id, numerator, denominator, metric_value: denominator ? numerator * 100 / denominator : null, coverage_value: candidate ? denominator * 100 / candidate : null,
            compliance_state: !candidate || !denominator || version.threshold === null ? 'NOT_EVALUABLE' : denominator * 100 < candidate * version.minimum_coverage ? 'PARTIAL_COVERAGE' : numerator * 100 >= denominator * version.threshold ? 'PASS' : 'FAIL', threshold: version.threshold, measurement_state: denominator ? 'MEASURED' : 'NOT_EVALUABLE' };
    });
    evaluation.quality_outcome = !input.rows.length ? 'NO_DATA' : results.every(r => r.compliance_state === 'PASS' && r.coverage_value === 100) ? 'PASS' : results.some(r => r.compliance_state === 'FAIL') ? 'FAIL' : 'INCOMPLETE';
    state.incidents.unshift(...findings);
    return { evaluation, results, rule_versions: versions };
}
export function createQualityDemo(project: string, scenario: DemoScenario = 'normal'): QualityTransport {
    if (!projects.has(project))
        projects.set(project, { inputs: [], rules: [], reports: [], incidents: [], keys: new Map() });
    const state = projects.get(project)!;
    return async <T>(path: string, options: RequestInit = {}): Promise<Envelope<T>> => {
        if (options.signal?.aborted)
            throw new DOMException('Aborted', 'AbortError');
        if (scenario === 'denied')
            throw new ApiError(403);
        if (scenario === 'expired')
            throw new ApiError(401);
        if (scenario === 'unavailable')
            throw new ApiError(503);
        const url = new URL(path, 'http://demo.invalid'), prefix = `/projects/${project}/`;
        if (!url.pathname.startsWith(prefix))
            throw new ApiError(404);
        const route = url.pathname.slice(prefix.length), method = options.method ?? 'GET';
        const meta: Envelope<T>['meta'] = { request_id: crypto.randomUUID() };
        const result = (data: unknown): Envelope<T> => ({ data: structuredClone(data) as T, meta });
        const list = (rows: unknown[]) => { const page = Number(url.searchParams.get('page') ?? 1), size = Number(url.searchParams.get('page_size') ?? 25); if (page < 1 || size < 1 || size > 100)
            throw new ApiError(422); const data = rows.slice((page - 1) * size, page * size); meta.page_info = { page, page_size: size, returned_count: data.length, has_next: page * size < rows.length, total_count: rows.length }; return result(data); };
        const asset = (id: string) => { const input = state.inputs.find(row => row.id === id); if (!input)
            throw new ApiError(404); return input; };
        const data = options.body instanceof FormData ? null : options.body ? JSON.parse(String(options.body)) : {};
        const revision = (value: {
            revision?: number;
        }) => { if (new Headers(options.headers).get('If-Match') !== `"${value.revision ?? 0}"`)
            throw new ApiError(412); };
        if (route === 'quality-assets')
            return result(state.inputs.map(publicInput));
        if (route.startsWith('csv-inputs') && options.body instanceof FormData) {
            const file = options.body.get('file');
            if (!(file instanceof File) || file.size > 10485760)
                throw new ApiError(413);
            const parsed = parseDemoCsv(new TextDecoder('utf-8', { fatal: true }).decode(await file.arrayBuffer()), String(options.body.get('separator') ?? 'AUTO'));
            const hash = Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256', await file.arrayBuffer()))).map(n => n.toString(16).padStart(2, '0')).join('');
            if (route.endsWith('/preview'))
                return result({ headers: parsed.headers, row_count: parsed.records.length, byte_count: file.size, sha256: hash, preview_rows: parsed.records.slice(0, 5), suggested_column_types:suggestTypes(parsed.headers,parsed.records) });
            const declared = JSON.parse(String(options.body.get('column_types') ?? '{}')) as Record<string,string>;
            if (Object.keys(declared).some(field=>!parsed.headers.includes(field)) || Object.values(declared).some(type=>!(type in columnTypes))) throw new Error('Revisa los tipos de las columnas.');
            const types = {...suggestTypes(parsed.headers,parsed.records),...declared}, fingerprint = hash + JSON.stringify(Object.entries(types).sort());
            const duplicate = state.inputs.find(input => input.fingerprint === fingerprint);
            if (duplicate)
                return result({ ...publicInput(duplicate), import_reused: true });
            const id = crypto.randomUUID(), input: Input = { id, name: String(options.body.get('name') ?? file.name), metadata_version_id: crypto.randomUUID(), local_input_id: crypto.randomUUID(), fields: parsed.headers, source_kind: 'CSV', row_count: parsed.records.length, input_row_count: parsed.records.length, input_byte_count: file.size, input_acquired_at: new Date().toISOString(), input_expires_at: new Date(Date.now() + 30 * 86400000).toISOString(), input_availability: 'AVAILABLE', input_complete: true, scope: { kind: 'CSV', filename: file.name, headers: parsed.headers, column_types: types }, fingerprint, lines: parsed.lines,
                rows: parsed.records.map(row => Object.fromEntries(parsed.headers.map((field, i) => [field, types[field] === 'NUMBER' && /^[+-]?(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)(?:[eE][+-]?[0-9]{1,3})?$/.test(row[i]) ? Number(row[i]) : row[i]]))) };
            state.inputs.unshift(input);
            return result(publicInput(input));
        }
        const assetRoute = route.match(/^assets\/([^/]+)\/(input|quality-overview)$/);
        if (assetRoute) {
            const input = asset(assetRoute[1]);
            if (assetRoute[2] === 'input')
                return result(publicInput(input));
            const reports = state.reports.filter(r => r.evaluation.asset_id === input.id);
            const sources: Record<string, Evaluation> = {}, results: EvaluationReport['results'] = [], versions: Version[] = [];
            for (const report of reports)
                for (const dimension of new Set(report.rule_versions.map(v => v.dimension)))
                    if (!sources[dimension]) {
                        sources[dimension] = report.evaluation;
                        const included = report.rule_versions.filter(v => v.dimension === dimension);
                        versions.push(...included);
                        results.push(...report.results.filter(r => included.some(v => v.id === r.rule_version_id)));
                    }
            return result({ latest_evaluation: reports[0]?.evaluation ?? null, dimension_evaluations: sources, results, rule_versions: versions });
        }
        if (route === 'quality-rules' && method === 'POST') {
            const input = asset(data.asset_id);
            const version = validateVersion(data.version, input, 1, state.inputs), rule: DemoRule = { id: crypto.randomUUID(), name: String(data.name), asset_id: input.id, enabled: true, revision: 0, current_version: version, versions: [version] };
            state.rules.unshift(rule);
            return result(rule);
        }
        if (route === 'quality-rules') {
            const search = (url.searchParams.get('q') ?? '').toLowerCase();
            return list(state.rules.filter(rule => rule.asset_id === url.searchParams.get('asset_id') && rule.name.toLowerCase().includes(search) && (!url.searchParams.has('enabled') || String(rule.enabled) === url.searchParams.get('enabled'))));
        }
        const ruleRoute = route.match(/^quality-rules\/([^/]+)(\/versions)?$/);
        if (ruleRoute) {
            const rule = state.rules.find(row => row.id === ruleRoute[1]);
            if (!rule)
                throw new ApiError(404);
            if (method !== 'GET') {
                revision(rule);
                if (ruleRoute[2]) {
                    const version = validateVersion(data, asset(rule.asset_id), rule.versions.length + 1, state.inputs);
                    rule.versions.unshift(version);
                    rule.current_version = version;
                }
                else {
                    if (typeof data.name === 'string')
                        rule.name = data.name;
                    if (typeof data.enabled === 'boolean')
                        rule.enabled = data.enabled;
                }
                rule.revision++;
            }
            return result(rule);
        }
        if (route === 'quality-evaluations' && method === 'POST') {
            const key = new Headers(options.headers).get('Idempotency-Key') ?? '';
            const previous = state.keys.get(key);
            if (previous) {
                if (previous.body !== options.body)
                    throw new ApiError(409);
                return result(state.reports.find(r => r.evaluation.id === previous.id)!.evaluation);
            }
            const selected = state.rules.filter(rule => (data.rule_ids as string[]).includes(rule.id));
            if (!selected.length || selected.some(rule => !rule.enabled || rule.asset_id !== data.asset_id || rule.current_version?.id !== data.expected_rule_versions[rule.id]))
                throw new ApiError(412);
            const report = measure(state, asset(data.asset_id), selected);
            state.reports.unshift(report);
            state.keys.set(key, { body: String(options.body), id: report.evaluation.id });
            return result(report.evaluation);
        }
        if (route === 'quality-evaluations') {
            return list(state.reports.map(r => r.evaluation).filter(e => (!url.searchParams.has('asset_id') || e.asset_id === url.searchParams.get('asset_id')) && (!url.searchParams.has('state') || e.state === url.searchParams.get('state')) && (!url.searchParams.get('date_from') || e.submitted_at >= url.searchParams.get('date_from')! + 'T00:00:00-05:00') && (!url.searchParams.get('date_to') || e.submitted_at <= url.searchParams.get('date_to')! + 'T23:59:59-05:00')));
        }
        const evaluationRoute = route.match(/^quality-evaluations\/([^/]+)(\/results)?$/);
        if (evaluationRoute) {
            const report = state.reports.find(r => r.evaluation.id === evaluationRoute[1]);
            if (!report)
                throw new ApiError(404);
            if (method === 'DELETE') {
                revision(report.evaluation);
                state.reports = state.reports.filter(r => r !== report);
                state.incidents = state.incidents.filter(i => i.evaluation_id !== report.evaluation.id);
                return result(undefined);
            }
            return result(evaluationRoute[2] ? report : report.evaluation);
        }
        if (route === 'quality-incidents') {
            return list(state.incidents.filter(i => ['asset_id', 'evaluation_id', 'status', 'severity', 'dimension'].every(field => !url.searchParams.get(field) || String(i[field as keyof Incident]) === url.searchParams.get(field)) && (!url.searchParams.get('q') || [i.rule_name, i.field_name, i.record_reference].some(value => value?.toLowerCase().includes(url.searchParams.get('q')!.toLowerCase())))).map(({ values, events, ...publicFields }) => { void values; void events; return publicFields; }));
        }
        const incidentRoute = route.match(/^quality-incidents\/([^/]+)\/(events|evidence)$/);
        if (incidentRoute) {
            const incident = state.incidents.find(i => i.id === incidentRoute[1]);
            if (!incident)
                throw new ApiError(404);
            if (incidentRoute[2] === 'evidence')
                return result({ available: true, values: incident.values, record_reference: incident.record_reference });
            if (method === 'POST') {
                revision(incident);
                const transitions: Record<string, string[]> = { OPEN: ['IN_PROGRESS', 'DISMISSED'], IN_PROGRESS: ['RESOLVED', 'DISMISSED'], RESOLVED: ['OPEN'], DISMISSED: ['OPEN'] };
                if (!transitions[incident.status].includes(data.status))
                    throw new ApiError(409);
                incident.status = data.status;
                incident.revision++;
                incident.events.push({ id: crypto.randomUUID(), to_status: data.status, comment: data.comment, created_at: new Date().toISOString() });
            }
            return result(incident.events);
        }
        throw new ApiError(404);
    };
}
