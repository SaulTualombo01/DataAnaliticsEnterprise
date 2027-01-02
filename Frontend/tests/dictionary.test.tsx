import { describe, expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import { createDemoGateway } from '../src/mocks/gateway';
import { Catalogo } from '../src/modules/catalogo/Catalogo';
import type { Asset, Field } from '../src/shared/contracts';
import examples from '../src/mocks/catalogo.examples.json';

const baseAsset = examples.asset_ok.body.data as Asset;
const baseField = examples.fields_ok.body.data[0] as Field;

async function open(asset: Partial<Asset>, fields: Partial<Field>[]) {
  const gateway = createDemoGateway(0);
  gateway.asset = vi.fn().mockResolvedValue({ ...baseAsset, ...asset });
  gateway.fields = vi.fn().mockResolvedValue({
    data: fields.map((field, index) => ({ ...baseField, id: `campo-${index}`, ...field })),
    meta: examples.fields_ok.body.meta,
  });
  render(<Catalogo gateway={gateway} projectId={baseAsset.project_id} assetId={baseAsset.id} onExpired={vi.fn()} />);
  await screen.findByRole('table');
  return (name: string) => within(screen.getByText(name, { selector: '.field-name' }).closest('tr')!).getAllByRole('cell').map(cell => cell.textContent);
}

describe('diccionario de datos', () => {
  it('muestra versión, procedencia, claves compuestas y aportes manuales de una tabla', async () => {
    const row = await open({ metadata_version_number: 3, synonyms: ['órdenes', 'ventas'] }, [
      { name: 'id', keys: [{ kind: 'primary_key', name: 'pk', position: 1, size: 1, target: null }] },
      { name: 'tenant', business_description: 'Empresa dueña', synonyms: ['empresa'], keys: [{ kind: 'foreign_key', name: 'fk', position: 2, size: 2, target: { namespace: 'core', name: 'parent', field_name: 'tenant', resolution: 'resolved' } }] },
      { name: 'oculto', keys: [{ kind: 'foreign_key', name: 'fk2', position: 1, size: 1, target: { namespace: 'core', name: 'privada', field_name: null, resolution: 'not_accessible' } }] },
      { name: 'libre', nullable: false, keys: [] },
    ]);
    expect(screen.getByText(/^Versión 3, del/)).toBeTruthy();
    expect(screen.getByText('Estructura declarada por el origen')).toBeTruthy();
    expect(screen.getByText('También conocido como: órdenes, ventas')).toBeTruthy();
    expect(row('id')[2]).toBe('Clave primaria');
    expect(row('tenant')[2]).toBe('Clave foránea (2 de 2) → core.parent.tenant');
    expect(row('tenant')[3]).toBe('Empresa dueñaSinónimos: empresa');
    expect(row('oculto')[2]).toBe('Clave foránea → core.privada, sin acceso al destino');
    expect(row('libre').slice(1)).toEqual(['No', 'Ninguna', 'Sin descripción']);
    expect(screen.queryByText(/El archivo no declara/)).toBeNull();
  });

  it('en un JSON inferido distingue lo desconocido de lo confirmado', async () => {
    const row = await open({ source_type: 'json', kind: 'json_collection', structure_origin: 'inferred', origin: { namespace: null, object_path: 'file:abc#/pedidos' } }, [
      { name: 'nota', native_type: 'json:null', logical_type: 'unknown', nullable: true, keys: null },
      { name: 'total', native_type: 'json:integer', logical_type: 'integer', nullable: false, keys: null },
      { name: 'ref', native_type: 'json:string|integer', logical_type: 'mixed', nullable: null, keys: null },
    ]);
    expect(screen.getByText('Archivo JSON · colección /pedidos')).toBeTruthy();
    expect(screen.getByText(/El archivo no declara tipos, nulos ni claves/)).toBeTruthy();
    expect(row('nota').slice(0, 3)).toEqual(['No determinado', 'Sí', 'No determinado']);
    expect(row('total').slice(0, 3)).toEqual(['integer', 'Sin nulos en lo analizado', 'No determinado']);
    expect(row('ref').slice(0, 3)).toEqual(['string|integer', 'No determinado', 'No determinado']);
  });

  it('señala el activo y los campos que ya no están en el origen', async () => {
    await open({ status: 'missing' }, [{ name: 'retirado', status: 'missing' }]);
    expect(screen.getAllByText('Ausente en el origen')).toHaveLength(2);
  });
});
