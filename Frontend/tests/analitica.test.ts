import { describe, expect, it } from 'vitest';
import { createAnaliticaApi } from '../src/modules/analitica/api/analiticaApi';
import type { KpiCode } from '../src/modules/analitica/api/analiticaApi';

const solicitud = {
  asset_id: 'f5671a70-c3d1-58ad-b14d-5ec5501146bc',
  kpi_codes: ['TICKET_PROMEDIO'] as KpiCode[],
};

describe('analiticaApi', () => {
  it('llama al endpoint con sesión y CSRF y devuelve el cuerpo del contrato', async () => {
    let recibidaCabeceraCsrf = false;
    let recibidoCuerpo: string | null = null;

    const api = createAnaliticaApi(async (entrada, init) => {
      const url = String(entrada);
      if (url.endsWith('/api/v1/auth/csrf')) {
        return { ok: true, status: 200, json: async () => ({ data: { header_name: 'X-CSRF-TOKEN', token: 'tok-123' }, meta: { request_id: '2f66e241-dd8b-508f-b5e1-85db372e9f2c' } }) } as Response;
      }
      const headers = init?.headers as Record<string, string> | undefined;
      if (headers) {
        for (const nombre of Object.keys(headers)) {
          if (nombre.toLowerCase() === 'x-csrf-token') recibidaCabeceraCsrf = true;
        }
      }
      recibidoCuerpo = typeof init?.body === 'string' ? init.body : null;
      return {
        ok: true,
        status: 201,
        json: async () => ({
          data: {
            evaluation_id: 'e1',
            read_id: 'r1',
            source_id: 's1',
            metadata_version_id: 'v1',
            asset_id: solicitud.asset_id,
            execution_state: 'completed',
            scope: { complete: true, rows_evaluated: 3, reason: null, rows_excluded: 0, exclusion_reasons: [], expected_rows: 3, coverage_ratio: 1.0 },
            evaluated_at: '2026-11-12T10:00:00Z',
            results: [{ kpi_code: 'TICKET_PROMEDIO', category: 'comercial', value: 42.13, unit: 'USD', status: 'ok', threshold_warning: null, threshold_critical: null, not_evaluable_reason: null }],
          },
          meta: { request_id: '2f66e241-dd8b-508f-b5e1-85db372e9f2c' },
        }),
      } as Response;
    });

    const datos = await api.evaluarKpis('2f66e241-dd8b-508f-b5e1-85db372e9f2c', solicitud);

    expect(recibidaCabeceraCsrf).toBe(true);
    expect(recibidoCuerpo).toContain('TICKET_PROMEDIO');
    expect(datos.read_id).toBe('r1');
    expect(datos.execution_state).toBe('completed');
    expect(datos.results[0].value).toBe(42.13);
  });

  it('traduce 403 a ApiError con code ACCESS_DENIED', async () => {
    const api = createAnaliticaApi(async () => ({
      ok: false,
      status: 403,
      json: async () => ({ type: 'about:blank', title: 'Acceso denegado', status: 403, detail: 'x', instance: '', code: 'ACCESS_DENIED', request_id: '2f66e241-dd8b-508f-b5e1-85db372e9f2c' }),
    } as Response));

    await expect(api.evaluarKpis('2f66e241-dd8b-508f-b5e1-85db372e9f2c', solicitud)).rejects.toMatchObject({ status: 403, code: 'ACCESS_DENIED' });
  });
});
