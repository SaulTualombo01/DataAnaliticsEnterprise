import { describe, expect, it, vi } from 'vitest';
import { cleanup, configure, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createGobiernoClient } from '../src/modules/gobierno/cliente';
import { DEMO, createGobiernoDemo } from '../src/modules/gobierno/demo';
import { Gobierno } from '../src/modules/gobierno/Gobierno';
import { PERMISOS } from '../src/modules/gobierno/tipos';
import type { GobiernoClient, Politica } from '../src/modules/gobierno/tipos';
import { RealApp } from '../src/platform/Workspace';
import type { PlatformClient } from '../src/platform/client';

// El demo espera 450 ms por llamada para simular la red; los recorridos largos superan los 5 s por defecto.
vi.setConfig({ testTimeout: 20_000 });
configure({ asyncUtilTimeout: 3000 });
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

  it('edita la política con JSON Merge Patch e If-Match', async () => {
    const fetcher = vi.fn<typeof fetch>().mockResolvedValueOnce(csrf()).mockResolvedValueOnce(respuesta(politica({ name: 'PII clientes', revision: 4 })));
    const p = await createGobiernoClient(fetcher).editarPolitica(DEMO.proyecto, politica(), { name: 'PII clientes', reason: 'Nombre más claro' });
    expect(p.name).toBe('PII clientes');
    const [ruta, init] = fetcher.mock.calls[1];
    expect(ruta).toBe(`/api/v1/projects/${DEMO.proyecto}/governance-policies/${politica().id}`);
    expect(init).toMatchObject({ method: 'PATCH', headers: { 'Content-Type': 'application/merge-patch+json', 'If-Match': '"3"' } });
    expect(JSON.parse(String(init!.body))).toEqual({ name: 'PII clientes', reason: 'Nombre más claro' });
  });

  it('agrega reglas y asocia activos en sus rutas, y rechaza la respuesta de otra política', async () => {
    const otra = politica({ id: '00000000-0000-4000-8000-000000000102' });
    const fetcher = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(csrf()).mockResolvedValueOnce(respuesta(politica({ revision: 4 })))
      .mockResolvedValueOnce(csrf()).mockResolvedValueOnce(respuesta(otra));
    const client = createGobiernoClient(fetcher);
    await client.agregarRegla(DEMO.proyecto, politica(), { type: 'CLASIFICACION_MINIMA', parameter: 'CONFIDENCIAL', reason: 'Ventas' });
    expect(fetcher.mock.calls[1][0]).toMatch(/\/rules$/);
    expect(JSON.parse(String(fetcher.mock.calls[1][1]!.body))).toEqual({ type: 'CLASIFICACION_MINIMA', parameter: 'CONFIDENCIAL', reason: 'Ventas' });
    await expect(client.asociarActivo(DEMO.proyecto, politica(), DEMO.activo, 'Pedidos')).rejects.toMatchObject({ status: 502 });
    expect(fetcher.mock.calls[3][0]).toMatch(/\/assets$/);
    expect(JSON.parse(String(fetcher.mock.calls[3][1]!.body))).toEqual({ asset_id: DEMO.activo, reason: 'Pedidos' });
  });

  it('no quita reglas ni retira activos con identificadores inválidos', async () => {
    const fetcher = vi.fn<typeof fetch>();
    const client = createGobiernoClient(fetcher);
    await expect(client.quitarRegla(DEMO.proyecto, politica(), 'regla-1', 'x')).rejects.toMatchObject({ status: 422 });
    await expect(client.retirarActivo(DEMO.proyecto, politica(), '../activo', 'x')).rejects.toMatchObject({ status: 422 });
    expect(fetcher).not.toHaveBeenCalled();
  });

  const version = (n: number, cambios: object = {}) => ({
    id: `00000000-0000-4000-8000-00000000070${n}`, project_id: DEMO.proyecto, resource_type: 'gobierno.politica', resource_id: politica().id,
    number: n, previous_version_id: null, created_at: '2026-12-01T10:00:00Z', actor_type: 'USER', actor_id: DEMO.actor, reason: 'Alta',
    representation_version: 1, state: '{"name":"PII"}', content_hash: 'a'.repeat(64), audit_event_id: null, ...cambios,
  });

  it('lista versiones y rechaza las de otro recurso', async () => {
    const info = { page_info: { page: 1, page_size: 25, returned_count: 1, has_next: false } };
    const fetcher = vi.fn<typeof fetch>().mockResolvedValueOnce(respuesta([version(2)], info)).mockResolvedValueOnce(respuesta([version(2, { resource_id: DEMO.activo })], info));
    const client = createGobiernoClient(fetcher);
    const pagina = await client.versiones(DEMO.proyecto, 'gobierno.politica', politica().id, 1);
    expect(pagina.items[0].number).toBe(2);
    expect(String(fetcher.mock.calls[0][0])).toBe(`/api/v1/projects/${DEMO.proyecto}/versions/gobierno.politica/${politica().id}?page=1&page_size=25`);
    await expect(client.versiones(DEMO.proyecto, 'gobierno.politica', politica().id, 1)).rejects.toMatchObject({ status: 502 });
  });

  it('compara dos versiones con from y to, y valida la respuesta', async () => {
    const [v1, v2] = [version(1), version(2)];
    const cambio = { field: 'name', change_type: 'MODIFICADO', old_value: '"PII"', new_value: '"PII clientes"' };
    const fetcher = vi.fn<typeof fetch>().mockResolvedValueOnce(respuesta({ from: v1, to: v2, changes: [cambio] })).mockResolvedValueOnce(respuesta({ from: v2, to: v1, changes: [] }));
    const client = createGobiernoClient(fetcher);
    const c = await client.compararVersiones(DEMO.proyecto, 'gobierno.politica', politica().id, v1.id, v2.id);
    expect(c.changes).toEqual([cambio]);
    const url = new URL(String(fetcher.mock.calls[0][0]), 'http://localhost');
    expect(url.pathname).toMatch(/\/comparison$/);
    expect(Object.fromEntries(url.searchParams)).toEqual({ from: v1.id, to: v2.id });
    await expect(client.compararVersiones(DEMO.proyecto, 'gobierno.politica', politica().id, v1.id, v2.id)).rejects.toMatchObject({ status: 502 });
    await expect(client.compararVersiones(DEMO.proyecto, 'catalogo.activo' as 'gobierno.politica', politica().id, v1.id, v2.id)).rejects.toMatchObject({ status: 422 });
    expect(fetcher).toHaveBeenCalledTimes(2);
  });

  const relacion = (cambios: object = {}) => ({
    id: '00000000-0000-4000-8000-000000000801', project_id: DEMO.proyecto, origin_asset_id: DEMO.activo, target_asset_id: DEMO.destino,
    type: 'ALIMENTA', description: '', status: 'ACTIVE', current_version_id: '00000000-0000-4000-8000-000000000802',
    created_at: '2026-12-01T10:00:00Z', created_by: DEMO.actor, retired_at: null, retired_by: null, ...cambios,
  });

  it('consulta el linaje con dirección y profundidad, y rechaza relaciones retiradas en el grafo', async () => {
    const grafo = (estado: string) => ({ asset_id: DEMO.activo, direction: 'DESTINOS', depth: 2, truncated: false,
      nodes: [{ asset_id: DEMO.activo, distance: 0 }, { asset_id: DEMO.destino, distance: 1 }], relations: [relacion({ status: estado })] });
    const fetcher = vi.fn<typeof fetch>().mockResolvedValueOnce(respuesta(grafo('ACTIVE'))).mockResolvedValueOnce(respuesta(grafo('RETIRED')));
    const client = createGobiernoClient(fetcher);
    expect((await client.linaje(DEMO.proyecto, DEMO.activo, 'DESTINOS', 2)).relations).toHaveLength(1);
    expect(String(fetcher.mock.calls[0][0])).toBe(`/api/v1/projects/${DEMO.proyecto}/assets/${DEMO.activo}/lineage?direction=DESTINOS&depth=2`);
    await expect(client.linaje(DEMO.proyecto, DEMO.activo, 'DESTINOS', 2)).rejects.toMatchObject({ status: 502 });
    await expect(client.linaje(DEMO.proyecto, DEMO.activo, 'DESTINOS', 6)).rejects.toMatchObject({ status: 422 });
    expect(fetcher).toHaveBeenCalledTimes(2);
  });

  it('registra y retira relaciones con CSRF y valida la respuesta', async () => {
    const fetcher = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(csrf()).mockResolvedValueOnce(respuesta(relacion(), {}, 201))
      .mockResolvedValueOnce(csrf()).mockResolvedValueOnce(respuesta(relacion({ status: 'RETIRED', retired_at: '2026-12-02T10:00:00Z', retired_by: DEMO.actor })))
      .mockResolvedValueOnce(csrf()).mockResolvedValueOnce(respuesta(relacion({ target_asset_id: DEMO.origen }), {}, 201));
    const client = createGobiernoClient(fetcher);
    const nueva = { origin_asset_id: DEMO.activo, target_asset_id: DEMO.destino, type: 'ALIMENTA' as const, description: null, reason: 'Nuevo KPI' };
    await client.registrarRelacion(DEMO.proyecto, nueva);
    const [ruta, init] = fetcher.mock.calls[1];
    expect(String(ruta)).toBe(`/api/v1/projects/${DEMO.proyecto}/lineage-relations`);
    expect(new Headers(init?.headers).get('X-CSRF-TOKEN')).toBe('token-m3');
    expect(JSON.parse(String(init?.body))).toEqual(nueva);
    expect((await client.retirarRelacion(DEMO.proyecto, relacion().id, 'Ya no se usa')).status).toBe('RETIRED');
    expect(String(fetcher.mock.calls[3][0])).toMatch(/\/lineage-relations\/0{8}-0000-4000-8000-000000000801\/retirements$/);
    expect(JSON.parse(String(fetcher.mock.calls[3][1]?.body))).toEqual({ reason: 'Ya no se usa' });
    await expect(client.registrarRelacion(DEMO.proyecto, nueva)).rejects.toMatchObject({ status: 502 });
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
    expect(screen.getByRole('img', { name: 'Gráfico de linaje del activo' })).toBeTruthy();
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

  const abrirDetalle = async (user: ReturnType<typeof userEvent.setup>, nombre: string) => {
    await user.click(screen.getByRole('tab', { name: 'Políticas' }));
    const fila = (await screen.findByText(nombre)).closest('li')!;
    await user.click(within(fila).getByRole('button', { name: 'Ver detalle' }));
    return fila;
  };

  it('agrega una regla de clasificación mínima y exige el nivel y el motivo', async () => {
    const user = userEvent.setup(); pantalla(createGobiernoDemo());
    const fila = await abrirDetalle(user, 'Retención de pedidos');
    expect(within(fila).getByText('Sin reglas: al evaluarla, la política no aplica.')).toBeTruthy();
    await user.click(within(fila).getByRole('button', { name: 'Agregar regla' }));
    await user.click(within(fila).getByLabelText('Tipo de regla'));
    await user.click(await screen.findByRole('option', { name: 'Clasificación mínima' }));
    await user.click(within(fila).getByRole('button', { name: 'Guardar regla' }));
    expect(await within(fila).findByText('Elige la clasificación mínima')).toBeTruthy();
    expect(within(fila).getByText('Indica el motivo del cambio')).toBeTruthy();
    await user.click(within(fila).getByLabelText('Clasificación mínima'));
    await user.click(await screen.findByRole('option', { name: 'Confidencial' }));
    await user.type(within(fila).getByLabelText('Motivo del cambio'), 'Pedidos con datos de clientes');
    await user.click(within(fila).getByRole('button', { name: 'Guardar regla' }));
    expect(await within(fila).findByText('Clasificación mínima: Confidencial', {}, { timeout: 3000 })).toBeTruthy();
    expect(within(fila).getByText(/1 regla ·/)).toBeTruthy();
  });

  it('asocia un activo del catálogo, rechaza uno ya asociado y retira con motivo', async () => {
    const user = userEvent.setup(); pantalla(createGobiernoDemo());
    const fila = await abrirDetalle(user, 'Retención de pedidos');
    await user.click(within(fila).getByRole('button', { name: 'Asociar activo' }));
    const activo = within(fila).getByLabelText('Activo (UUID)');
    await user.type(activo, 'abc');
    expect(await within(fila).findByText('Introduce el UUID de un activo del catálogo')).toBeTruthy();
    await user.clear(activo); await user.type(activo, DEMO.activo);
    await user.type(within(fila).getByLabelText('Motivo del cambio'), 'Pedidos');
    await user.click(within(fila).getByRole('button', { name: 'Guardar asociación' }));
    expect(await within(fila).findByText('Ese activo ya está asociado a la política')).toBeTruthy();
    await user.clear(activo); await user.type(activo, DEMO.origen);
    await user.click(within(fila).getByRole('button', { name: 'Guardar asociación' }));
    expect(await within(fila).findByText(DEMO.origen, {}, { timeout: 3000 })).toBeTruthy();
    await user.click(within(fila).getByRole('button', { name: `Retirar el activo ${DEMO.origen}` }));
    await user.click(within(fila).getByRole('button', { name: 'Retirar activo' }));
    expect(within(fila).getByText('Indica el motivo del cambio')).toBeTruthy();
    await user.type(within(fila).getByLabelText('Motivo para retirar el activo'), 'Asociado por error');
    await user.click(within(fila).getByRole('button', { name: 'Retirar activo' }));
    await waitFor(() => expect(within(fila).queryByText(DEMO.origen)).toBeNull(), { timeout: 3000 });
  });

  it('edita los datos solo si algo cambió', async () => {
    const user = userEvent.setup(); pantalla(createGobiernoDemo());
    const fila = await abrirDetalle(user, 'Retención de pedidos');
    await user.click(within(fila).getByRole('button', { name: 'Editar datos' }));
    await user.type(within(fila).getByLabelText('Motivo del cambio'), 'Revisión anual');
    await user.click(within(fila).getByRole('button', { name: 'Guardar cambios' }));
    expect(await within(fila).findByText('No cambiaste ningún dato.')).toBeTruthy();
    const nombre = within(fila).getByLabelText('Nombre');
    await user.clear(nombre); await user.type(nombre, 'Retención de pedidos 5 años');
    await user.click(within(fila).getByRole('button', { name: 'Guardar cambios' }));
    expect(await within(fila).findByText('Retención de pedidos 5 años', {}, { timeout: 3000 })).toBeTruthy();
    expect(screen.getByText('Política actualizada')).toBeTruthy();
  });

  it('sin permisos de edición muestra el detalle solo para consultar', async () => {
    const user = userEvent.setup(); pantalla(createGobiernoDemo(), [PERMISOS.politicasLeer]);
    const fila = await abrirDetalle(user, 'Clasificación mínima de ventas');
    expect(within(fila).getByText('Clasificación mínima: Confidencial')).toBeTruthy();
    expect(within(fila).getByText(DEMO.activo)).toBeTruthy();
    for (const boton of ['Editar datos', 'Agregar regla', 'Asociar activo', 'Quitar', 'Retirar']) {
      expect(within(fila).queryByRole('button', { name: new RegExp(boton) })).toBeNull();
    }
  });

  it('muestra el linaje con más profundidad y registra una relación nueva', async () => {
    const user = userEvent.setup(); pantalla(createGobiernoDemo(), todos, DEMO.activo);
    const grafico = await screen.findByRole('img', { name: 'Gráfico de linaje del activo' });
    expect(within(grafico).queryByText(DEMO.tablero.slice(0, 8))).toBeNull();
    await user.click(screen.getByLabelText('Profundidad'));
    await user.click(await screen.findByRole('option', { name: '2 niveles' }));
    const profundo = await screen.findByRole('img', { name: 'Gráfico de linaje del activo' }, { timeout: 3000 });
    await waitFor(() => expect(within(profundo).getByText(DEMO.tablero.slice(0, 8))).toBeTruthy(), { timeout: 3000 });
    expect(within(profundo).getByText(DEMO.fuente.slice(0, 8))).toBeTruthy();
    expect(within(profundo).getByText('Origen · nivel 2')).toBeTruthy();

    await user.click(screen.getByRole('button', { name: 'Registrar relación' }));
    await user.click(screen.getByRole('button', { name: 'Guardar relación' }));
    expect(await screen.findByText('Elige el tipo de relación')).toBeTruthy();
    await user.type(screen.getByLabelText('Otro activo (UUID)'), DEMO.origen);
    await user.click(screen.getByLabelText('Tipo de relación'));
    await user.click(await screen.findByRole('option', { name: 'Copia' }));
    await user.type(screen.getByLabelText('Motivo del cambio'), 'Prueba de ciclo');
    await user.click(screen.getByRole('button', { name: 'Guardar relación' }));
    expect(await screen.findByText(/crearía un ciclo/, {}, { timeout: 3000 })).toBeTruthy();
    await user.clear(screen.getByLabelText('Otro activo (UUID)'));
    await user.type(screen.getByLabelText('Otro activo (UUID)'), DEMO.tablero);
    await user.click(screen.getByRole('button', { name: 'Guardar relación' }));
    expect(await screen.findByText('Relación registrada', {}, { timeout: 3000 })).toBeTruthy();
    const lista = await screen.findByRole('list', { name: 'Relaciones de linaje vigentes' }, { timeout: 3000 });
    await waitFor(() => expect(within(lista).getAllByRole('listitem')).toHaveLength(5), { timeout: 3000 });
  });

  it('retira una relación con motivo y sin permiso de gestión no ofrece cambios', async () => {
    const user = userEvent.setup(); pantalla(createGobiernoDemo(), todos, DEMO.activo);
    const lista = await screen.findByRole('list', { name: 'Relaciones de linaje vigentes' });
    expect(within(lista).getAllByRole('listitem')).toHaveLength(2);
    await user.click(within(lista).getByRole('button', { name: `Retirar la relación Este activo hacia ${DEMO.destino.slice(0, 8)}` }));
    await user.click(screen.getByRole('button', { name: 'Retirar relación' }));
    expect(screen.getByText('Indica el motivo del cambio')).toBeTruthy();
    await user.type(screen.getByLabelText('Motivo del retiro'), 'El KPI se dejó de calcular');
    await user.click(screen.getByRole('button', { name: 'Retirar relación' }));
    expect(await screen.findByText('Relación retirada', {}, { timeout: 3000 })).toBeTruthy();
    await waitFor(() => expect(within(screen.getByRole('list', { name: 'Relaciones de linaje vigentes' })).getAllByRole('listitem')).toHaveLength(1), { timeout: 3000 });
    cleanup();
    pantalla(createGobiernoDemo(), todos.filter(p => p !== PERMISOS.linajeAdministrar), DEMO.activo);
    await screen.findByRole('list', { name: 'Relaciones de linaje vigentes' });
    expect(screen.queryByRole('button', { name: 'Registrar relación' })).toBeNull();
    expect(screen.queryByRole('button', { name: /^Retirar la relación/ })).toBeNull();
  });

  it('no registra una relación que ya está vigente', async () => {
    const client = createGobiernoDemo();
    const registrar = vi.spyOn(client, 'registrarRelacion');
    const user = userEvent.setup(); pantalla(client, todos, DEMO.activo);
    await user.click(await screen.findByRole('button', { name: 'Registrar relación' }));
    await user.type(screen.getByLabelText('Otro activo (UUID)'), DEMO.destino);
    await user.click(screen.getByLabelText('Tipo de relación'));
    await user.click(await screen.findByRole('option', { name: 'Alimenta' }));
    await user.type(screen.getByLabelText('Motivo del cambio'), 'Repetida');
    await user.click(screen.getByRole('button', { name: 'Guardar relación' }));
    expect(await screen.findByText('Esa relación ya está registrada y vigente.', {}, { timeout: 3000 })).toBeTruthy();
    expect(registrar).not.toHaveBeenCalled();
  });

  it('muestra el error de red al cargar versiones y linaje, y se recupera al reintentar', async () => {
    const client = createGobiernoDemo();
    const versiones = client.versiones.bind(client);
    const linaje = client.linaje.bind(client);
    vi.spyOn(client, 'versiones').mockRejectedValueOnce(new TypeError('Failed to fetch')).mockImplementation(versiones);
    vi.spyOn(client, 'linaje').mockRejectedValueOnce(new TypeError('Failed to fetch')).mockImplementation(linaje);
    const user = userEvent.setup(); pantalla(client, todos, DEMO.activo);
    await user.click(await screen.findByRole('button', { name: 'Ver versiones' }));
    await user.click(await screen.findByRole('button', { name: 'Volver a intentar' }));
    expect(await screen.findByRole('list', { name: 'Versiones registradas' }, { timeout: 3000 })).toBeTruthy();
    await user.click(screen.getByLabelText('Profundidad'));
    await user.click(await screen.findByRole('option', { name: '2 niveles' }));
    await user.click(await screen.findByRole('button', { name: 'Volver a intentar' }, { timeout: 3000 }));
    await waitFor(() => expect(screen.getByText('Origen · nivel 2')).toBeTruthy(), { timeout: 3000 });
  });

  it('compara las versiones de la ficha del activo', async () => {
    const user = userEvent.setup(); pantalla(createGobiernoDemo(), todos, DEMO.activo);
    await user.click(await screen.findByRole('button', { name: 'Ver versiones' }));
    const lista = await screen.findByRole('list', { name: 'Versiones registradas' });
    expect(within(lista).getAllByRole('listitem')).toHaveLength(2);
    expect(within(lista).getByText('Vigente')).toBeTruthy();
    await user.click(screen.getByRole('button', { name: 'Comparar' }));
    const tabla = await screen.findByRole('table', { name: 'Cambios de la versión 1 a la 2' }, { timeout: 3000 });
    const fila = within(tabla).getByRole('row', { name: /Clasificación/ });
    expect(within(fila).getByText('Modificado')).toBeTruthy();
    expect(within(fila).getByText('Interna')).toBeTruthy();
    expect(within(fila).getByText('Confidencial')).toBeTruthy();
  });

  it('muestra el contenido de una versión de política y exige dos versiones distintas', async () => {
    const user = userEvent.setup(); pantalla(createGobiernoDemo());
    const fila = await abrirDetalle(user, 'Datos personales protegidos');
    await user.click(within(fila).getByRole('button', { name: 'Ver versiones' }));
    const lista = await within(fila).findByRole('list', { name: 'Versiones registradas' });
    expect(within(lista).getAllByRole('listitem')).toHaveLength(3);
    const primera = within(lista).getByText('Versión 1').closest('li')!;
    await user.click(within(primera).getByRole('button', { name: 'Ver contenido' }));
    const contenido = within(primera).getByLabelText('Contenido de la versión 1');
    expect(within(contenido).getByText('Borrador')).toBeTruthy();
    expect(within(contenido).getByText('Sin reglas')).toBeTruthy();
    await user.click(within(fila).getByLabelText('Desde'));
    await user.click(await screen.findByRole('option', { name: /^Versión 3 ·/ }));
    await user.click(within(fila).getByRole('button', { name: 'Comparar' }));
    expect(within(fila).getByText('Elige dos versiones distintas')).toBeTruthy();
    await user.click(within(fila).getByLabelText('Desde'));
    await user.click(await screen.findByRole('option', { name: /^Versión 1 ·/ }));
    await user.click(within(fila).getByRole('button', { name: 'Comparar' }));
    const tabla = await within(fila).findByRole('table', { name: 'Cambios de la versión 1 a la 3' }, { timeout: 3000 });
    expect(within(tabla).getByRole('row', { name: /Estado/ })).toBeTruthy();
    expect(within(tabla).getByText('Exige un responsable')).toBeTruthy();
  });

  it('una edición crea una versión nueva y sin historial no se ofrecen versiones', async () => {
    const client = createGobiernoDemo();
    const [p] = (await client.politicas(DEMO.proyecto, { q: 'Retención' }, 1)).items;
    const editada = await client.editarPolitica(DEMO.proyecto, p, { name: 'Retención 5 años', reason: 'Plazo legal' });
    const versiones = await client.versiones(DEMO.proyecto, 'gobierno.politica', p.id, 1);
    expect(versiones.items.map(v => v.number)).toEqual([2, 1]);
    expect(versiones.items[0]).toMatchObject({ id: editada.current_version_id, reason: 'Plazo legal' });
    const sinCambio = await client.editarPolitica(DEMO.proyecto, editada, { name: 'Retención 5 años', reason: 'Igual' });
    expect(sinCambio.revision).toBe(editada.revision);
    const user = userEvent.setup(); pantalla(createGobiernoDemo(), [PERMISOS.politicasLeer]);
    const fila = await abrirDetalle(user, 'Retención de pedidos');
    expect(within(fila).queryByRole('button', { name: 'Ver versiones' })).toBeNull();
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
