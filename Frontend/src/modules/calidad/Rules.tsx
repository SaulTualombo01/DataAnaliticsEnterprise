import {useState} from 'react';
import {useQualityApi, queryPath, label, metricFormula, percentage, ruleCondition, type Asset, type Rule} from './api';
import {useApiQuery} from './useApiQuery';
import {useQualityNotice, Dialog, ErrorMessage, Form, Loading, Pagination, Status, Button, Input, Select, Table, FilterPanel} from './ui';
import {columnTypes, fieldIssue, fieldType, maxFields, ruleTypes, validateFields} from './ruleFields';

const kinds = {
    REQUIRED: ['COMPLETENESS', 'Valores obligatorios'],
    UNIQUE_KEY: ['UNIQUENESS', 'Clave única'],
    EMAIL: ['VALIDITY', 'Formato de correo'],
    NUMBER_RANGE: ['VALIDITY', 'Rango numérico'],
    ALLOWED_VALUES: ['VALIDITY', 'Valores permitidos'],
    FIELD_EQUALS: ['CONSISTENCY', 'Igualdad entre campos'],
    FOREIGN_KEY: ['CONSISTENCY', 'Referencia entre activos'],
    REFERENCE_EQUALS: ['ACCURACY', 'Comparar con referencia'],
    WITHIN_AGE: ['TIMELINESS', 'Vigencia temporal']
} as const;
type Kind = keyof typeof kinds;

export function Rules({project, asset, canManage}: { project: string; asset: Asset; canManage: boolean }) {
    const api = useQualityApi();
    const base = `/projects/${project}/quality-rules`;
    const [page, setPage] = useState(1);
    const [refresh, setRefresh] = useState(0);
    const [error, setError] = useState<unknown>();
    const [open, setOpen] = useState(false);
    const [editing, setEditing] = useState<Rule>();
    const [detail, setDetail] = useState<Rule>();
    const [kind, setKind] = useState<Kind>('REQUIRED');
    const [selectedFields, setSelectedFields] = useState<string[]>([]);
    const [rangeMinimum, setRangeMinimum] = useState('');
    const [saving, setSaving] = useState(false);
    const [notice, setNotice] = useQualityNotice();
    const [renaming, setRenaming] = useState<Rule>();
    const [filters, setFilters] = useState({search: '', enabled: ''});
    const [filterRevision, setFilterRevision] = useState(0);
    const current = editing?.versions?.[0];
    const definition = current?.definition;
    const initial = (key: string, fallback = '') => definition?.[key] == null ? fallback : String(definition[key]);
    const {data: rows = [], info, loading, error: queryError} = useApiQuery<Rule[]>(queryPath(base, {
        asset_id: asset.id, page, q: filters.search, enabled: filters.enabled
    }), {refreshKey: refresh});

    async function inspect(rule: Rule) {
        try {
            const r = await api<Rule>(`${base}/${rule.id}`);
            setDetail(r.data);
        } catch (e) {
            setError(e);
        }
    }

    async function toggle(rule: Rule) {
        setSaving(true);
        setNotice('');
        try {
            await api(`${base}/${rule.id}`, {
                method: 'PATCH',
                headers: {'Content-Type': 'application/merge-patch+json', 'If-Match': `"${rule.revision}"`},
                body: JSON.stringify({enabled: !rule.enabled})
            });
            setRefresh(v => v + 1);
            setError(undefined);
            setNotice(`Regla «${rule.name}» ${rule.enabled ? 'desactivada. No se incluirá en nuevas evaluaciones; su historial se conserva.' : 'activada.'}`);
        } catch (e) {
            setError(e);
        } finally {
            setSaving(false);
        }
    }

    async function edit(rule: Rule) {
        setSaving(true);
        try {
            const response = await api<Rule>(`${base}/${rule.id}`);
            const kind = response.data.versions?.[0]?.definition.kind;
            if (typeof kind !== 'string' || !(kind in kinds)) throw new Error('No se pudo cargar la configuración de la regla.');
            setEditing(response.data);
            setKind(kind as Kind);
            setSelectedFields((response.data.versions?.[0]?.definition.fields as string[]) ?? []);
            setRangeMinimum(String(response.data.versions?.[0]?.definition.minimum ?? ''));
            setOpen(true);
            setError(undefined);
        } catch (e) {setError(e);} finally {setSaving(false);}
    }

    return <>
        <div className="toolbar flex flex-row flex-wrap items-center justify-between gap-4 mb-2"><span>Reglas de {asset.name}</span>{canManage ? <Button variant="primary" disabled={saving} onClick={() => {
            setEditing(undefined);
            setKind('REQUIRED');
            setSelectedFields([]); setRangeMinimum('');
            setOpen(true);
        }}>+ Crear regla</Button> : null}</div>
        <p className="help">Cada conjunto conserva sus propias reglas. Para retirar una regla, desactívala: dejará de usarse en nuevas evaluaciones y conservará su historial.</p>
        <FilterPanel title="Filtrar reglas"><Form key={filterRevision} noValidate variant="filters" label="Buscar reglas" submit={async data => {
            setFilters({search: String(data.get('search')).trim(), enabled: String(data.get('enabled'))}); setPage(1);
        }}><div className="rule-filters grid grid-cols-1 md:grid-cols-2 gap-4"><label className="field-label flex flex-col gap-2">Buscar por nombre<Input name="search" type="search" maxLength={160} defaultValue={filters.search}/></label>
            <label className="field-label flex flex-col gap-2">Estado de la regla<Select name="enabled" aria-label="Estado de la regla" defaultValue={filters.enabled}><option value="">Todas las reglas</option><option value="true">Activas</option><option value="false">Inactivas</option></Select></label></div></Form>
            <Button variant="link" className="mt-2" onClick={() => {setFilters({search: '', enabled: ''});setFilterRevision(v => v + 1);setPage(1);}}>Limpiar filtros de reglas</Button></FilterPanel>
        {notice ? <div className="notice notice-info my-4" role="status">{notice}</div> : null}
        <ErrorMessage error={error ?? queryError}/>{loading ? <Loading/> : rows.length ? <div className="table-scroll max-w-full overflow-x-auto">
            <Table className="data-table rules-table">
                <thead>
                <tr>
                    <th>Regla</th>
                    <th>Condición y dimensión</th>
                    <th>Fórmula y umbral</th>
                    <th>Versión vigente</th>
                    <th>Estado</th>
                    <th>Acciones</th>
                </tr>
                </thead>
                <tbody>{rows.map(r => <tr key={r.id}>
                    <td data-label="Regla"><strong>{r.name}</strong><small className="dimension-label mono">{r.id.slice(0, 8)} · revisión {r.revision}</small></td>
                    <td data-label="Condición">{ruleCondition(r.current_version)}<small className="dimension-label">{r.current_version ? label(r.current_version.dimension) : 'Sin dimensión'}</small></td>
                    <td data-label="Fórmula"><span className="formula-text">{metricFormula(r.current_version?.dimension ?? '')}</span><small className="dimension-label">Umbral: {r.current_version?.threshold == null ? 'Sin calificación' : percentage(r.current_version.threshold)}</small></td>
                    <td data-label="Versión vigente"><span className="version-tag">v{r.current_version?.version_number ?? '—'} · inmutable</span><small className="dimension-label">{r.current_version?.formula_version ?? 'Sin fórmula informada'}</small></td>
                    <td data-label="Estado"><Status value={r.enabled ? 'ACTIVE' : 'INACTIVE'}/></td>
                    <td data-label="Acciones"><div className="actions flex flex-wrap gap-2">
                        <Button onClick={() => void inspect(r)}>Ver versiones</Button>
                        {canManage ? <details className="row-actions" onKeyDown={e => {if(e.key === 'Escape'){e.currentTarget.open = false; e.currentTarget.querySelector('summary')?.focus();}}}><summary>Gestionar regla</summary><div>
                            <Button disabled={saving}
                                    onClick={() => void toggle(r)}>{r.enabled ? 'Desactivar' : 'Activar'}</Button>
                            <Button disabled={saving} onClick={() => void edit(r)}>Modificar regla</Button>
                            <Button disabled={saving} onClick={() => setRenaming(r)}>Cambiar nombre</Button>
                        </div></details> : null}</div></td>
                </tr>)}</tbody>
            </Table>
        </div> :
        <div className="empty p-6">No hay reglas que coincidan con esta consulta. Define qué necesitas medir o limpia los filtros.</div>}<Pagination
        info={info} onPage={setPage}/>
        {detail ? <section className="result-panel surface-card p-6 mt-6">
            <div className="toolbar flex flex-row flex-wrap items-center justify-between gap-4 mb-4"><h2>{detail.name}</h2>
                <Button onClick={() => setDetail(undefined)}>Cerrar detalle</Button>
            </div>
            <p>Las versiones se conservan para reproducir las mediciones anteriores.</p>{detail.versions?.map(v => <div
            className="version" key={v.id}>
            <strong>Versión {v.version_number} · {label(v.dimension)}</strong><span>Umbral: {v.threshold == null ? 'Sin calificación' : percentage(v.threshold)} · Cobertura mínima: {percentage(v.minimum_coverage)}</span>
            <p>{ruleCondition(v)}</p><p className="formula-text">{metricFormula(v.dimension)}</p><details><summary>Parámetros de la versión</summary><pre>{JSON.stringify(v.definition, null, 2)}</pre></details>
        </div>)}</section> : null}
        {open ? <Dialog title={editing ? 'Modificar regla' : 'Crear regla'} close={() => setOpen(false)}>
            <p>{editing ? `Los resultados anteriores de ${editing.name} conservarán su versión.` : 'La regla se aplicará únicamente al activo seleccionado.'}</p>
            <Form noValidate cancel={() => setOpen(false)} label={editing ? 'Guardar nueva versión' : 'Crear regla'}
                  submitDisabled={selectedFields.length < (kind === 'FIELD_EQUALS' ? 2 : 1) || selectedFields.length > maxFields(kind) || selectedFields.some(f=>!!fieldIssue(asset,kind,f,selectedFields))}
                  submit={async data => {
                      const fields = selectedFields;
                      validateFields(asset,kind,fields);
                      const definition: Record<string, unknown> = {
                          kind,
                          fields,
                          blank_is_missing: data.get('blank') === 'on'
                      };
                      if (kind === 'NUMBER_RANGE') {
                          definition.minimum = Number(data.get('minimum'));
                          definition.maximum = Number(data.get('maximum'));
                          if (!Number.isFinite(definition.minimum) || !Number.isFinite(definition.maximum) || Number(definition.minimum) > Number(definition.maximum)) throw new Error('El mínimo debe ser menor o igual al máximo.');
                      }
                      if (kind === 'ALLOWED_VALUES') {
                          const values = [...new Set(String(data.get('values')).split(',').map(v => v.trim()).filter(Boolean))];
                          if (!values.length || values.length > 200) throw new Error('Define entre 1 y 200 valores permitidos.');
                          if (fieldType(fields[0],ruleTypes(asset)) === 'NUMBER' && values.some(v=>!Number.isFinite(Number(v)))) throw new Error('Los valores permitidos de esta columna deben ser números.');
                          definition.allowed_values = values;
                      }
                      if (['REFERENCE_EQUALS', 'FOREIGN_KEY'].includes(kind)) Object.assign(definition, {
                          reference_id: data.get('reference_id'),
                          reference_version: data.get('reference_version'),
                          reference_key: kind === 'FOREIGN_KEY' ? fields[0] : data.get('reference_key'),
                          reference_field: data.get('reference_field'),
                          tolerance: kind === 'REFERENCE_EQUALS' && fieldType(fields[0],ruleTypes(asset)) === 'NUMBER' ? Number(data.get('tolerance') ?? 0) : 0
                      });
                      if (kind === 'WITHIN_AGE') definition.max_age_seconds = Number(data.get('age'));
                      const version = {
                          dimension: kinds[kind][0],
                          definition,
                          threshold: data.get('threshold') === '' ? null : Number(data.get('threshold')),
                          minimum_coverage: 100,
                          critical: data.get('critical') === 'on'
                      };
                      const name = editing?.name ?? String(data.get('name'));
                      if (editing) await api(`${base}/${editing.id}/versions`, {
                          method: 'POST',
                          headers: {'If-Match': `"${editing.revision}"`},
                          body: JSON.stringify(version)
                      });
                      else await api(base, {
                          method: 'POST',
                          body: JSON.stringify({asset_id: asset.id, name: data.get('name'), version})
                      });
                      setOpen(false);
                      if (!editing) {setPage(1);setFilters({search: '', enabled: ''});setFilterRevision(v => v + 1);}
                      setRefresh(v => v + 1);
                      setDetail(undefined);
                      setNotice(editing ? `Nueva versión de «${name}» guardada. Las evaluaciones anteriores conservan su configuración.` : `Regla «${name}» guardada en «${asset.name}».`);
                  }}>
                {!editing ? <label className="field-label flex flex-col gap-2">Nombre de la regla<Input name="name" required maxLength={160}/></label> : null}
                <label className="field-label flex flex-col gap-2">Qué evaluar<Select value={kind}
                                          onChange={e => {setKind(e.target.value as Kind);setSelectedFields([]);setRangeMinimum('');}}>{Object.entries(kinds).filter(([key]) => asset.source_kind !== 'TC13' || !['FOREIGN_KEY', 'REFERENCE_EQUALS'].includes(key)).map(([key, value]) =>
                    <option key={key} value={key}>{value[1]}</option>)}</Select></label>
                <fieldset className="choices">
                    <legend>Campos {kind === 'FIELD_EQUALS' ? '(selecciona dos)' : maxFields(kind) === 1 ? '(selecciona uno)' : '(hasta 20)'}</legend>
                    <p className="help">{selectedFields.length} / {maxFields(kind)} seleccionados. Desmarca un campo para sustituirlo. Los tipos incompatibles están deshabilitados.</p>
                    {asset.fields.map(f => {
                        const issue = fieldIssue(asset,kind,f,selectedFields);
                        const checked = selectedFields.includes(f);
                        const disabled = !checked && (!!issue || selectedFields.length >= maxFields(kind));
                        return <label className="check field-label flex flex-row flex-wrap items-center gap-2 my-2" key={f} title={issue}>
                            <Input type="checkbox" name="fields" aria-label={f} value={f} checked={checked} disabled={disabled}
                                   onChange={e=>setSelectedFields(previous=>e.target.checked?[...previous,f]:previous.filter(field=>field!==f))}/>
                            <span>{f}</span><small className="text-muted-foreground">{columnTypes[fieldType(f,ruleTypes(asset))]}{issue ? ` · ${issue}` : ''}</small>
                        </label>;
                    })}</fieldset>
                {!asset.fields.some(f=>!fieldIssue(asset,kind,f,[])) ? <p role="status" className="notice notice-warning my-4">Este CSV no tiene columnas compatibles con esta regla. Consulta los tipos del archivo o reintenta su lectura.</p> : null}
                {kind === 'REQUIRED' ?
                    <label className="check field-label flex flex-row items-center gap-2 my-2"><Input type="checkbox" name="blank" defaultChecked={definition?.blank_is_missing !== false}/>Considerar vacíos y
                        espacios como faltantes</label> : null}
                {kind === 'NUMBER_RANGE' ?
                    <div className="form-grid grid grid-cols-1 sm:grid-cols-2 gap-4"><label className="field-label flex flex-col gap-2">Mínimo<Input name="minimum" type="number" step="any"
                                                                   value={rangeMinimum} onChange={e=>setRangeMinimum(e.target.value)} required/></label><label className="field-label flex flex-col gap-2">Máximo<Input name="maximum"
                                                                                                         type="number"
                                                                                                         step="any"
                                                                                                         min={rangeMinimum === '' ? undefined : Number(rangeMinimum)}
                                                                                                         defaultValue={initial('maximum')} required/></label>
                    </div> : null}
                {kind === 'ALLOWED_VALUES' ? <label className="field-label flex flex-col gap-2">Valores permitidos, separados por coma<Input name="values" required
                                                                                                 defaultValue={Array.isArray(definition?.allowed_values) ? definition.allowed_values.join(', ') : ''} placeholder="activo, inactivo"/></label> : null}
                {['REFERENCE_EQUALS', 'FOREIGN_KEY'].includes(kind) ? <><label className="field-label flex flex-col gap-2">Referencia confiable<Input
                    name="reference_id" required placeholder="Identificador de referencia configurada" defaultValue={initial('reference_id')}/></label><label className="field-label flex flex-col gap-2">Versión de referencia<Input
                    name="reference_version" required placeholder="UUID de metadatos del CSV de referencia" defaultValue={initial('reference_version')}/></label>{kind === 'REFERENCE_EQUALS' ? <label className="field-label flex flex-col gap-2">Campo clave de la entrada<Select
                    name="reference_key" defaultValue={initial('reference_key', asset.fields[0])}>{asset.fields.map(f => <option key={f}>{f}</option>)}</Select></label> : <p className="help">La clave local será el campo seleccionado. Debe tener el mismo tipo que la clave de referencia.</p>}<label className="field-label flex flex-col gap-2">Campo
                    de referencia<Input name="reference_field" required
                                        defaultValue={initial('reference_field')}/></label>{kind === 'REFERENCE_EQUALS' && selectedFields.length === 1 && fieldType(selectedFields[0],ruleTypes(asset)) === 'NUMBER' ? <label className="field-label flex flex-col gap-2">Tolerancia
                    numérica<Input name="tolerance" type="number" min="0" step="any"
                                   defaultValue={initial('tolerance', '0')}/></label> : null}</> : null}
                {kind === 'WITHIN_AGE' ?
                    <label className="field-label flex flex-col gap-2">Vigencia en segundos<Input name="age" type="number" min="1" max="315360000" required
                                                      defaultValue={initial('max_age_seconds', '86400')}/></label> : null}
                <label className="field-label flex flex-col gap-2">Umbral mínimo (%)<Input name="threshold" type="number" min="0" max="100" step="0.01" aria-describedby="rule-threshold-help"
                                               defaultValue={current?.threshold ?? ''} placeholder="Ej.: 98 para exigir 98 %"/></label><p className="help" id="rule-threshold-help">Escala de 0 a 100: 98 significa 98 %, mientras que 0,98 significa 0,98 %. Si lo dejas vacío, la medida no se calificará.</p><p className="help">El
                piloto exige cobertura del 100 %. Un formato válido no demuestra exactitud.</p><label className="check field-label flex flex-row items-center gap-2 my-2"><Input
                name="critical" type="checkbox" defaultChecked={current?.critical ?? false}/>Regla crítica</label>
            </Form></Dialog> : null}
        {renaming ? <Dialog title="Cambiar nombre de regla" close={() => setRenaming(undefined)}>
            <Form noValidate label="Guardar nombre" cancel={() => setRenaming(undefined)} submit={async data => {
                const name = String(data.get('name')).trim();
                await api(`${base}/${renaming.id}`, {
                    method: 'PATCH',
                    headers: {'Content-Type': 'application/merge-patch+json', 'If-Match': `"${renaming.revision}"`},
                    body: JSON.stringify({name})
                });
                setRenaming(undefined); setDetail(undefined); setRefresh(v => v + 1);
                setFilters({search: '', enabled: ''});setFilterRevision(v => v + 1);
                setNotice(`Nombre de regla actualizado a «${name}».`);
            }}><label className="field-label flex flex-col gap-2">Nombre de la regla<Input name="name" required maxLength={160} defaultValue={renaming.name}/></label></Form>
        </Dialog> : null}
    </>;
}
