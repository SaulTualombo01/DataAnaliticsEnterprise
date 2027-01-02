import {useCallback, useEffect, useMemo, useState, type CSSProperties} from 'react';
import {LazyMotion, domAnimation, MotionConfig} from 'motion/react';
import type {Gateway, DemoScenario} from '../../shared/contracts';
import {ApiError} from '../../shared/errors';
import {QualityApiContext, assetLabel, type Asset, type Evaluation, type InputMetadata, type QualityTransport} from './api';
import {useApiQuery} from './useApiQuery';
import {Button, Card, ErrorMessage, Loading, PanelIcon, Select, useQualityNotice} from './ui';
import {Rules} from './Rules';
import {Evaluations} from './Evaluations';
import {EvaluationWizard} from './EvaluationWizard';
import {QualityOverview} from './QualityOverview';
import {Incidents} from './Incidents';
import {CsvUpload} from './CsvUpload';
import {CatalogAsset} from './CatalogAsset';
import {createQualityDemo} from './demo';
import '../../index.css';
import './quality.css';
import {Toaster, createToastManager} from '../../components/ui/toast';

type Props = {project: string; gateway: Gateway; permissions?: string[]; onExpired(): void; scenario?: DemoScenario};
export function Calidad({project, gateway, permissions = [], onExpired, scenario = 'normal'}: Props) {
    const toastManager = useMemo(() => createToastManager(), []);
    const demo = useMemo(() => gateway.demo ? createQualityDemo(project, scenario) : null, [gateway, project, scenario]);
    const transport = useMemo<QualityTransport>(() => async (path, options) => {
        try {
            const api = demo ?? gateway.quality;
            if (!api) throw new Error('No se pudo conectar Calidad con la plataforma.');
            return await api(path, options);
        } catch (failure) {
            if (failure instanceof ApiError && failure.status === 401) onExpired();
            throw failure;
        }
    }, [demo, gateway, onExpired]);
    return <QualityApiContext.Provider value={transport}><LazyMotion features={domAnimation}><MotionConfig reducedMotion="user">
        <Toaster toastManager={toastManager}><section className="quality-module" aria-label="Gestión de calidad"><QualityWorkspace key={project} project={project} permissions={permissions} demo={!!gateway.demo}/></section></Toaster>
    </MotionConfig></LazyMotion></QualityApiContext.Provider>;
}

function QualityWorkspace({project, permissions, demo}: {project: string; permissions: string[]; demo: boolean}) {
    const [tab, setTab] = useState('Panel');
    const [assetId, setAssetId] = useState('');
    const [epoch, setEpoch] = useState(0);
    const [upload, setUpload] = useState(false);
    const [catalogOpen, setCatalogOpen] = useState(false);
    const [catalogAssets, setCatalogAssets] = useState<Asset[]>([]);
    const [wizard, setWizard] = useState(false);
    const [selected, setSelected] = useState<string>();
    const [incidentEvaluation, setIncidentEvaluation] = useState<string>();
    const [notice, setNotice] = useQualityNotice();
    const canRead = demo || permissions.includes('m2.results.read');
    const canRules = demo || permissions.includes('m2.rules.manage');
    const canUpload = demo || permissions.includes('m2.inputs.upload');
    const canExecute = demo || permissions.includes('m2.evaluations.execute');
    const canIncidents = demo || permissions.includes('m2.incidents.manage');
    const q = useApiQuery<Asset[]>(canRead ? `/projects/${project}/quality-assets` : null, {refreshKey: epoch});
    const assets = [...(q.data ?? []), ...catalogAssets.filter(item => !q.data?.some(saved => saved.id === item.id))];
    const selectedAsset = assets.find(item => item.id === assetId) ?? assets[0];
    const input = useApiQuery<InputMetadata>(canRead && selectedAsset ? `/projects/${project}/assets/${selectedAsset.id}/input` : null, {refreshKey:epoch});
    const asset = selectedAsset ? {...selectedAsset,...input.data, fields: input.data?.scope?.headers ?? selectedAsset.fields} : undefined;
    const refresh = useCallback(() => setEpoch(value => value + 1), []);
    useEffect(() => { if (q.data && !q.data.some(item => item.id === assetId) && !catalogAssets.some(item => item.id === assetId)) setAssetId(q.data[0]?.id ?? ''); }, [q.data, assetId, catalogAssets]);
    function history(id?: string) { setSelected(id); setTab('Evaluaciones'); }
    function created(evaluation: Evaluation) { setWizard(false); setSelected(evaluation.id); setAssetId(evaluation.asset_id); setTab('Evaluaciones'); refresh(); setNotice('Evaluación solicitada. El estado se actualiza automáticamente.'); }
    if (!canRead) return <Card className="empty p-6"><h2>Sin acceso a Calidad en este proyecto</h2><p>Solicita el rol Analista de calidad o un permiso de consulta a tu administrador.</p></Card>;
    const tabs = ['Panel', 'Evaluaciones', 'Reglas', ...(canIncidents ? ['Incidencias'] : [])];
    return <>
        {demo ? <p className="help">Modo de demostración: los archivos y cambios de Calidad permanecen solo en esta pestaña. Usa el modo real para guardarlos en PostgreSQL.</p> : null}
        <div className="quality-toolbar surface-card flex flex-wrap items-end justify-between gap-3 p-6 mb-5">
            <div className="min-w-0 grow basis-full lg:basis-64"><label className="mb-2 block" htmlFor="quality-asset">Archivo para analizar</label><Select id="quality-asset" value={asset?.id ?? ''} disabled={!assets.length || q.loading} onChange={event => {setAssetId(event.target.value);setSelected(undefined);setIncidentEvaluation(undefined);}}>
                {!assets.length ? <option value="">Todavía no hay archivos subidos</option> : assets.map(item => <option key={item.id} value={item.id}>{assetLabel(item)}</option>)}
            </Select></div>
            <Button disabled={q.loading} onClick={refresh}>Actualizar archivos</Button>
            {!demo && canExecute ? <Button onClick={() => setCatalogOpen(true)}>Usar activo de M1</Button> : null}
            {canUpload ? <Button variant="primary" onClick={() => setUpload(true)}><PanelIcon name="upload"/>Subir CSV</Button> : null}
        </div>
        <nav className="quality-tabs" aria-label="Vistas de calidad" style={{'--tab-count': tabs.length, '--tab-active': tabs.indexOf(tab)} as CSSProperties}>{tabs.map(name => <Button key={name} variant="segment" aria-current={tab === name ? 'page' : undefined} onClick={() => {setTab(name);setNotice('');}}>{name}</Button>)}</nav>
        {notice ? <div className="notice notice-success mb-4" role="status">{notice}</div> : null}
        <ErrorMessage error={q.error ?? input.error}/>
        {q.loading || (selectedAsset && input.loading) ? <Loading/> : q.error || input.error ? <Button onClick={refresh}>Reintentar</Button> : tab === 'Incidencias' && canIncidents ? <Incidents project={project} assets={assets} canEvidence={demo || permissions.includes('m2.evidence.read')} initialAssetId={incidentEvaluation ? asset?.id : undefined} evaluationId={incidentEvaluation} clearFilter={() => setIncidentEvaluation(undefined)}/> : !asset ?
            <Card className="empty px-6 py-14"><PanelIcon name="upload"/><h2>Comienza con un archivo CSV</h2><p>Sube el archivo, define sus reglas y ejecuta una evaluación para localizar errores por campo y fila.</p>{canUpload ? <Button variant="primary" className="mt-3" onClick={() => setUpload(true)}>Subir mi primer CSV</Button> : null}</Card> :
            tab === 'Reglas' ? <Rules key={asset.id} project={project} asset={asset} canManage={canRules}/> :
            tab === 'Evaluaciones' ? <Evaluations key={asset.id} project={project} asset={asset} canManage={canExecute} canIncidents={canIncidents} canDelete={demo || permissions.includes('m2.evaluations.delete')} onDeleted={() => {setSelected(undefined);refresh();setNotice('Análisis eliminado. Se conservaron el CSV y las reglas.');}} onCreate={() => setWizard(true)} initialSelectedId={selected} refreshKey={epoch} onIncidents={id => {setIncidentEvaluation(id);setTab('Incidencias');}}/> :
            <QualityOverview project={project} asset={asset} canManage={canExecute} canIncidents={canIncidents} refreshKey={epoch} onCreate={() => setWizard(true)} onHistory={history} onRules={() => setTab('Reglas')} onIncidents={() => {setIncidentEvaluation(undefined);setTab('Incidencias');}}/>}
        {upload ? <CsvUpload project={project} close={() => setUpload(false)} imported={async item => {setUpload(false);setAssetId(item.id);setTab('Reglas');refresh();setNotice(item.import_reused ? 'Este CSV ya estaba registrado; se reutilizó su entrada.' : 'CSV guardado. Ahora puedes definir sus reglas.');}}/> : null}
        {wizard && asset ? <EvaluationWizard project={project} assets={assets} initialAssetId={asset.id} close={() => setWizard(false)} created={created}/> : null}
        {catalogOpen ? <CatalogAsset project={project} close={() => setCatalogOpen(false)} selected={item => {
            setCatalogAssets(previous => [...previous.filter(value => value.id !== item.id), item]);
            setAssetId(item.id); setTab('Reglas'); setCatalogOpen(false);
        }}/> : null}
    </>;
}
