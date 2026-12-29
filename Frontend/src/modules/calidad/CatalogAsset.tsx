import {type Asset, type InputMetadata, useQualityApi} from './api';
import {Dialog, Form, Input} from './ui';

export function CatalogAsset({project, close, selected}: {project: string; close(): void; selected(asset: Asset): void}) {
    const api = useQualityApi();
    return <Dialog title="Activo del catálogo M1" close={close}>
        <p className="dialog-intro">Usa el identificador del activo registrado en Catálogo. La evaluación solicitará una lectura live a TC13 con tus permisos actuales.</p>
        <Form label="Consultar activo" cancel={close} submit={async data => {
            const id = String(data.get('asset_id')).trim().toLowerCase();
            if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(id)) throw new Error('Introduce el UUID del activo del catálogo.');
            const {data: input} = await api<InputMetadata>(`/projects/${project}/assets/${id}/input`);
            if (input.input_kind !== 'TC13_LIVE') throw new Error('Este identificador corresponde a un CSV local, selecciona el activo de M1.');
            selected({...input, id, name: input.scope?.name ?? id, fields: input.scope?.headers ?? [], source_kind: 'TC13'});
        }}>
            <label className="field-label flex flex-col gap-2">Identificador del activo<Input name="asset_id" required maxLength={36} placeholder="UUID del activo en M1"/></label>
            <p className="help">Requiere acceso a los metadatos del catálogo. Al evaluar también se comprobarán las concesiones tc13.reads.create y tc13.content.read sobre ese activo. Las reglas con referencias a otro activo todavía no se admiten en live.</p>
        </Form>
    </Dialog>;
}
