import { describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createGobiernoClient } from '../src/modules/gobierno/cliente';
import { DEMO, createGobiernoDemo } from '../src/modules/gobierno/demo';
import { Gobierno } from '../src/modules/gobierno/Gobierno';
import { PERMISOS } from '../src/modules/gobierno/tipos';
import type { GobiernoClient, Politica } from '../src/modules/gobierno/tipos';
import { RealApp } from '../src/platform/Workspace';
import type { PlatformClient } from '../src/platform/client';
import type { Gateway } from '../src/shared/contracts';

const rid = '00000000-0000-4000-8000-0000000000aa';
const respuesta = (data: unknown, extra: object = {}, status = 200) =>
  new Response(JSON.stringify({ data, meta: { request_id: rid, ...extra } }), { status, headers: { 'Content-Type': 'application/json' } });
const csrf = () => respuesta({ header_name: 'X-CSRF-TOKEN', token: 'token-m3' });
const politica = (cambios: Partial<Politica> = {}): Politica => ({
  id: '00000000-0000-4000-8000-000000000101', project_id: DEMO.proyecto, name: 'PII', description: '', category: 'PRIVACIDAD',
  owner_id: DEMO.actor, status: 'DRAFT', revision: 3, current_version_id: '00000000-0000-4000-8000-000000000201', asset_ids: [], rules: [],
  created_at: '2026-12-01T10:00:00Z', created_by: DEMO.actor, updated_at: '2026-12-01T10:00:00Z', ...cambios,
});
const todos = Object.values(PERMISOS);
const pantalla = (client: GobiernoClient, permisos: readonly string[] = todos, activoInicial?: string) =>
  render(<Gobierno client={client} proyecto={DEMO.proyecto} permisos={permisos} usuario={DEMO.actor} expirada={() => undefined} activoInicial={activoInicial} />);

describe('cliente HTTP de gobierno', () => {
  it('cambia el estado con CSRF e If-Match de la revisión leída', async () => {
    const fetcher = vi.fn<typeof fetch>().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(respuesta(politica({ status: 'ACTIVE', revision: 4 })));
    const p = await createGobiernoClient(fetcher).cambiarEstado(DEMO.proyecto, politica(), 'ACTIVE', 'Aprobada');
    expect(p.status).toBe('ACTIVE');
    const [ruta, init] = fetcher.mock.calls[1];
    expect(ruta).toBe(`/api/v1/projects/${DEMO.proyecto}/governance-policies/${politica().id}/status-changes`);
    expect(init).toMatchObject({ method: 'POST', credentials: 'same-origin', cache: 'no-store', headers: { 'X-CSRF-TOKEN': 'token-m3', 'If-Match': '"3"' } });
    expect(JSON.parse(String(init!.body))).toEqual({ status: 'ACTIVE', reason: 'Aprobada' });
  });

  it('crea la ficha sin If-Match y la actualiza con la revisión', async () => {
    const ficha = { project_id: DEMO.proyecto, asset_id: DEMO.activo, owner_id: null, classification: 'INTERNA', revision: 0, current_version_id: rid, updated_at: '2026-12-01T10:00:00Z', updated_by: DEMO.actor };
    const fetcher = vi.fn<typeof fetch>().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(respuesta(ficha)).mockResolvedValueOnce(csrf()).mockResolvedValueOnce(respuesta({ ...ficha, revision: 1 }));
    const client = createGobiernoClient(fetcher);
    await client.guardarFicha(DEMO.proyecto, DEMO.activo, null, { owner_id: null, classification: 'INTERNA', reason: 'Alta' });
    await client.guardarFicha(DEMO.proyecto, DEMO.activo, 0, { owner_id: null, classification: 'INTERNA', reason: 'Cambio' });
    expect(fetcher.mock.calls[1][1]!.headers).not.toHaveProperty('If-Match');
    expect(fetcher.mock.calls[3][1]!.headers).toMatchObject({ 'If-Match': '"0"' });
  });

  it('envía filtros y paginación de auditoría y rechaza eventos de otro proyecto', async () => {
    const evento = { id: rid, actor_type: 'USER', actor_id: DEMO.actor, organization_id: null, project_id: DEMO.proyecto, resource_type: 'gobierno.politica', resource_id: null, action: 'm3.policies.create', occurred_at: '2026-12-01T10:00:00Z', outcome: 'SUCCESS', request_id: rid, safe_details: '{}' };
    const info = { page_info: { page: 2, page_size: 25, returned_count: 1, has_next: false } };
    const fetcher = vi.fn<typeof fetch>().mockResolvedValueOnce(respuesta([evento], info)).mockResolvedValueOnce(respuesta([{ ...evento, project_id: DEMO.activo }], info));
    const client = createGobiernoClient(fetcher);
    const pagina = await client.auditoria(DEMO.proyecto, { action: 'm3.policies.create', outcome: 'SUCCESS', from: '2026-12-01T00:00:00.000Z' }, 2);
    expect(pagina).toMatchObject({ page: 2, hasNext: false, items: [{ id: rid }] });
    const url = new URL(String(fetcher.mock.calls[0][0]), 'http://localhost');
    expect(Object.fromEntries(url.searchParams)).toEqual({ action: 'm3.policies.create', outcome: 'SUCCESS', from: '2026-12-01T00:00:00.000Z', page: '2', page_size: '25' });
    await expect(client.auditoria(DEMO.proyecto, {}, 2)).rejects.toMatchObject({ status: 502 });
  });

  it('conserva el código y la referencia de un error sin mostrar el detalle del servidor', async () => {
    const fetcher = vi.fn<typeof fetch>().mockResolvedValue(new Response(JSON.stringify({ code: 'VALIDATION_ERROR', request_id: rid, detail: 'owner_id interno' }), { status: 422 }));
    const error = await createGobiernoClient(fetcher).resumen(DEMO.proyecto, DEMO.activo).catch(e => e);
    expect(error).toMatchObject({ status: 422, code: 'VALIDATION_ERROR', requestId: rid });
    expect(error.message).not.toContain('owner_id interno');
  });

  it('no construye rutas con identificadores inválidos', async () => {
    const fetcher = vi.fn<typeof fetch>();
    await expect(createGobiernoClient(fetcher).resumen('../otro', DEMO.activo)).rejects.toMatchObject({ status: 422 });
    expect(fetcher).not.toHaveBeenCalled();
  });
});

describe('espacio de trabajo real', () => {
  const org = '00000000-0000-4000-8000-0000000000b1';
  const plataforma = (seleccionado: boolean, permisos: string[]) => ({
    admin: vi.fn().mockResolvedValue({ platform_permissions: [], companies: [], selected_organization: null, organization_permissions: [] }),
    selected: vi.fn().mockResolvedValue(seleccionado ? { organization_id: org, organization_name: 'Empresa', project_id: DEMO.proyecto, project_name: 'Ventas', project_status: 'active', membership_id: rid, role_code: 'RESPONSABLE_GOBIERNO' } : null),
    permissions: vi.fn().mockResolvedValue(permisos.map(permission => ({ permission, scopes: [{ resource_scope: 'PROJECT', resource_id: null }] }))),
    contexts: vi.fn().mockResolvedValue({ data: [], meta: { request_id: rid, page_info: { page: 1, page_size: 25, returned_count: 0, has_next: false } } }),
  }) as unknown as PlatformClient;
  const gateway = (platform: PlatformClient): Gateway => ({
    platform, profile: vi.fn().mockResolvedValue({ id: DEMO.actor, email: 'gobierno@example.test', display_name: 'Gobierno' }),
    login: vi.fn(), logout: vi.fn(), asset: vi.fn(), fields: vi.fn(),
  });

  it('monta Gobierno con el proyecto y los permisos de la sesión', async () => {
    const user = userEvent.setup(); render(<RealApp gateway={gateway(plataforma(true, [PERMISOS.resumen]))} />);
    await user.click(await screen.findByRole('button', { name: 'M3 Gobierno' }));
    expect(await screen.findByRole('tab', { name: 'Activo' })).toBeTruthy();
    expect(screen.queryByRole('tab', { name: 'Políticas' })).toBeNull();
    expect(screen.queryByRole('heading', { name: 'Vista aún no integrada' })).toBeNull();
  });

  it('sin proyecto seleccionado pide elegir uno', async () => {
    const user = userEvent.setup(); render(<RealApp gateway={gateway(plataforma(false, []))} />);
    await user.click(await screen.findByRole('button', { name: 'M3 Gobierno' }));
    expect(await screen.findByRole('heading', { name: 'Selecciona un proyecto de trabajo' })).toBeTruthy();
  });
});

describe('pantalla de gobierno', () => {
  it('muestra solo las pestañas que permite la función del usuario', () => {
    pantalla(createGobiernoDemo(), [PERMISOS.politicasLeer]);
    expect(screen.getByRole('tab', { name: 'Políticas' })).toBeTruthy();
    expect(screen.queryByRole('tab', { name: 'Activo' })).toBeNull();
    expect(screen.queryByRole('tab', { name: 'Auditoría' })).toBeNull();
    expect(screen.queryByRole('button', { name: 'Nueva política' })).toBeNull();
  });

  it('sin permisos de gobierno explica cómo obtener acceso', () => {
    pantalla(createGobiernoDemo(), ['m1.assets.read']);
    expect(screen.getByRole('heading', { name: 'Sin acceso a gobierno en este proyecto' })).toBeTruthy();
  });

  it('abre un activo y muestra cumplimiento, linaje, ficha e historial', async () => {
    pantalla(createGobiernoDemo(), todos, DEMO.activo);
    expect(await screen.findByText('Resultado por política')).toBeTruthy();
    expect(screen.getAllByText('Datos personales protegidos').length).toBeGreaterThan(0);
    expect(screen.getByLabelText('Linaje directo del activo')).toBeTruthy();
    expect(screen.getByText('Ficha de gobierno')).toBeTruthy();
    expect(await screen.findByText('Activo registrado en el catálogo')).toBeTruthy();
  });

  it('valida el identificador del activo antes de consultar', async () => {
    const client = createGobiernoDemo();
    const resumen = vi.spyOn(client, 'resumen');
    const user = userEvent.setup(); pantalla(client);
    await user.type(screen.getByLabelText('Identificador del activo'), 'no-es-un-uuid');
    await user.click(screen.getByRole('button', { name: 'Abrir activo' }));
    expect(screen.getByText(/Introduce un UUID/)).toBeTruthy();
    expect(resumen).not.toHaveBeenCalled();
  });

  it('valida la ficha en tiempo real y exige el motivo', async () => {
    const user = userEvent.setup(); pantalla(createGobiernoDemo(), todos, DEMO.activo);
    await user.click(await screen.findByRole('button', { name: 'Editar ficha' }));
    const responsable = screen.getByLabelText(/Responsable \(UUID/);
    await user.clear(responsable); await user.type(responsable, 'abc');
    expect(await screen.findByText('Introduce el UUID del responsable o déjalo vacío')).toBeTruthy();
    await user.clear(responsable);
    await user.click(screen.getByRole('button', { name: 'Guardar ficha' }));
    expect(await screen.findByText('Indica el motivo del cambio')).toBeTruthy();
  });

  it('crea una política en borrador desde el formulario', async () => {
    const user = userEvent.setup(); pantalla(createGobiernoDemo());
    await user.click(screen.getByRole('tab', { name: 'Políticas' }));
    await screen.findByText('Retención de pedidos');
    await user.click(screen.getByRole('button', { name: 'Nueva política' }));
    await user.click(screen.getByRole('button', { name: 'Crear política' }));
    expect(await screen.findByText('Escribe un nombre')).toBeTruthy();
    await user.type(screen.getByLabelText('Nombre'), 'Acceso a facturación');
    await user.click(screen.getByLabelText('Categoría'));
    await user.click(await screen.findByRole('option', { name: 'Acceso' }));
    await user.click(screen.getByRole('button', { name: 'Crear política' }));
    await waitFor(() => expect(screen.getByText('Acceso a facturación')).toBeTruthy());
    const fila = screen.getByText('Acceso a facturación').closest('li')!;
    expect(within(fila).getByText('Borrador')).toBeTruthy();
  });

  it('lista la auditoría con su actividad y valida el código de acción', async () => {
    const user = userEvent.setup(); pantalla(createGobiernoDemo());
    await user.click(screen.getByRole('tab', { name: 'Auditoría' }));
    expect(await screen.findByRole('table', { name: 'Eventos de auditoría del proyecto' })).toBeTruthy();
    expect(await screen.findByRole('group', { name: /Actividad por día/ })).toBeTruthy();
    await user.type(screen.getByLabelText('Acción'), 'Crear Política');
    await user.click(screen.getByRole('button', { name: 'Filtrar' }));
    expect(screen.getByText('Usa un código de acción como m3.policies.create')).toBeTruthy();
  });

  it('al elegir un día de la actividad filtra la lista por ese día local', async () => {
    const client = createGobiernoDemo();
    const ahora = new Date(); ahora.setHours(12, 0, 0, 0);
    const suceso = { id: rid, actor_type: 'USER', actor_id: DEMO.actor, organization_id: null, project_id: DEMO.proyecto, resource_type: 'gobierno.politica', resource_id: null, action: 'm3.policies.create', occurred_at: ahora.toISOString(), outcome: 'DENIED' as const, request_id: rid, safe_details: '{}' };
    const auditoria = vi.spyOn(client, 'auditoria').mockImplementation(async (_p, _f, page, _s, tamano = 25) => ({ items: [suceso], page, pageSize: tamano, hasNext: false }));
    const user = userEvent.setup(); pantalla(client);
    await user.click(screen.getByRole('tab', { name: 'Auditoría' }));
    const dia = await screen.findByRole('button', { name: /: 1 evento, 1 denegado$/ });
    await user.click(dia);
    const inicio = new Date(ahora); inicio.setHours(0, 0, 0, 0);
    const fin = new Date(inicio); fin.setDate(fin.getDate() + 1);
    expect(auditoria.mock.lastCall?.[1]).toMatchObject({ from: inicio.toISOString(), to: fin.toISOString() });
    expect(dia.getAttribute('aria-pressed')).toBe('true');
    await user.click(screen.getByRole('button', { name: 'Quitar día' }));
    expect(auditoria.mock.lastCall?.[1]).toMatchObject({ from: undefined, to: undefined });
  });

  it('si el periodo no cabe en el tope de páginas lo avisa en vez de mostrar días en cero', async () => {
    const client = createGobiernoDemo();
    const suceso = (page: number) => ({ id: rid.slice(0, -2) + String(page).padStart(2, '0'), actor_type: 'USER', actor_id: DEMO.actor, organization_id: null, project_id: DEMO.proyecto, resource_type: 'gobierno.politica', resource_id: null, action: 'm3.policies.create', occurred_at: new Date().toISOString(), outcome: 'SUCCESS' as const, request_id: rid, safe_details: '{}' });
    vi.spyOn(client, 'auditoria').mockImplementation(async (_p, _f, page, _s, tamano = 25) => ({ items: [suceso(page)], page, pageSize: tamano, hasNext: true }));
    const user = userEvent.setup(); pantalla(client);
    await user.click(screen.getByRole('tab', { name: 'Auditoría' }));
    expect(await screen.findByText(/Se cargaron los 10 eventos más recientes/)).toBeTruthy();
    expect((screen.getAllByRole('button', { name: /: sin cargar$/ })[0] as HTMLButtonElement).disabled).toBe(true);
  });
});
