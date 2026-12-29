import {render, screen, waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {expect, it, vi} from 'vitest';
import {CatalogAsset} from '../src/modules/calidad/CatalogAsset';
import {EvaluationWizard} from '../src/modules/calidad/EvaluationWizard';
import {QualityApiContext, type QualityTransport} from '../src/modules/calidad/api';

const project = '11111111-1111-4111-8111-111111111111';
const assetId = '22222222-2222-4222-8222-222222222222';
const version = '33333333-3333-4333-8333-333333333333';
const input = {asset_id: assetId, metadata_version_id: version, input_kind: 'TC13_LIVE', input_availability: 'LIVE_ONLY', scope: {name: 'Clientes M1', headers: ['correo'], rule_column_types: {correo: 'EMAIL'}}};
const envelope = (data: unknown) => ({data, meta: {request_id: project}});

it('M2 consulta metadatos M1 con acción explícita y sin solicitar contenido', async () => {
    const user = userEvent.setup(), selected = vi.fn(), api = vi.fn().mockResolvedValue(envelope(input));
    render(<QualityApiContext.Provider value={api as QualityTransport}><CatalogAsset project={project} close={vi.fn()} selected={selected}/></QualityApiContext.Provider>);
    expect(api).not.toHaveBeenCalled();
    await user.type(screen.getByLabelText('Identificador del activo'), assetId);
    await user.click(screen.getByRole('button', {name: 'Consultar activo'}));
    await waitFor(() => expect(selected).toHaveBeenCalledWith(expect.objectContaining({id: assetId, source_kind: 'TC13', fields: ['correo']})));
    expect(api).toHaveBeenCalledTimes(1); expect(api.mock.calls[0][0]).toBe(`/projects/${project}/assets/${assetId}/input`);
});

it('M2 no conecta un CSV local como activo TC13', async () => {
    const user = userEvent.setup(), selected = vi.fn(), api = vi.fn().mockResolvedValue(envelope({...input, input_kind: 'M2_CSV_UPLOAD'}));
    render(<QualityApiContext.Provider value={api as QualityTransport}><CatalogAsset project={project} close={vi.fn()} selected={selected}/></QualityApiContext.Provider>);
    await user.type(screen.getByLabelText('Identificador del activo'), assetId); await user.click(screen.getByRole('button', {name: 'Consultar activo'}));
    await screen.findByRole('alert'); expect(selected).not.toHaveBeenCalled();
});

it('el asistente M2 permite live y envía versiones e idempotencia sin local_input_id', async () => {
    const user = userEvent.setup(), created = vi.fn();
    const rule = {id: project, name: 'Correo requerido', enabled: true, revision: 0, current_version: {id: version, dimension: 'COMPLETENESS', definition: {kind: 'REQUIRED', fields: ['correo']}, version_number: 1, threshold: 95, minimum_coverage: 100, critical: false}};
    const api = vi.fn(async (path: string, options?: RequestInit) => envelope(options?.method === 'POST'
        ? {id: project, asset_id: assetId, state: 'COMPLETED', read_id: version}
        : path.includes('quality-rules') ? [rule] : input));
    render(<QualityApiContext.Provider value={api as QualityTransport}><EvaluationWizard project={project} assets={[{id: assetId, name: 'Clientes M1', metadata_version_id: version, fields: ['correo'], source_kind: 'TC13'}]} initialAssetId={assetId} close={vi.fn()} created={created}/></QualityApiContext.Provider>);
    await screen.findByText('Lectura live del activo mediante TC13');
    await user.click(screen.getByRole('button', {name: 'Continuar a reglas'}));
    await user.click(await screen.findByRole('checkbox'));
    await user.click(screen.getByRole('button', {name: 'Revisar evaluación'}));
    await user.click(screen.getByRole('button', {name: 'Iniciar evaluación'}));
    await waitFor(() => expect(created).toHaveBeenCalledTimes(1));
    const submission = api.mock.calls.find(([, options]) => options?.method === 'POST')!;
    expect(JSON.parse(String(submission[1]?.body))).toEqual({input_kind: 'TC13_LIVE', asset_id: assetId, metadata_version_id: version, rule_ids: [project], expected_rule_versions: {[project]: version}});
    expect(submission[1]?.headers).toEqual({'Idempotency-Key': expect.any(String)});
});
