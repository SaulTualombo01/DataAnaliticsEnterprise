import { useId, useState } from 'react';
import { zodResolver } from '@hookform/resolvers/zod';
import { Controller, useForm } from 'react-hook-form';
import type { z } from 'zod';
import { ChevronDown, Plus } from 'lucide-react';

import { Button } from '@/components/ui/button';
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Field, FieldDescription, FieldError, FieldGroup, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { toast } from '@/components/ui/toast';
import { ApiError, message } from '@/shared/errors';
import { Iman } from '@/shared/movimiento';
import { cn } from '@/lib/utils';
import { Aparecer, Cargando, Fallo, Insignia, Paginacion, Vacio } from './comunes';
import { DetallePolitica } from './DetallePolitica';
import { esquemaPolitica } from './esquemas';
import { CATEGORIA, ESTADO_POLITICA, formatoFecha, plural } from './etiquetas';
import { useCarga } from './useCarga';
import type { Categoria, EstadoPolitica, FiltroPoliticas, GobiernoClient, Politica } from './tipos';
import { CATEGORIAS, ESTADOS_POLITICA, PERMISOS } from './tipos';

type Props = { client: GobiernoClient; proyecto: string; permisos: ReadonlySet<string>; usuario: string; expirada(): void };

const TODAS = 'TODAS';
const OPCIONES_ESTADO = [{ value: TODAS, label: 'Todos los estados' }, ...ESTADOS_POLITICA.map(e => ({ value: e, label: ESTADO_POLITICA[e].texto }))];
const OPCIONES_CATEGORIA = [{ value: TODAS, label: 'Todas las categorías' }, ...CATEGORIAS.map(c => ({ value: c, label: CATEGORIA[c] }))];
/** Transiciones que ofrece la pantalla; el servidor valida el ciclo de vida completo. */
const SIGUIENTES: Record<EstadoPolitica, { estado: EstadoPolitica; texto: string }[]> = {
  DRAFT: [{ estado: 'ACTIVE', texto: 'Activar' }, { estado: 'RETIRED', texto: 'Retirar' }],
  ACTIVE: [{ estado: 'INACTIVE', texto: 'Desactivar' }],
  INACTIVE: [{ estado: 'ACTIVE', texto: 'Reactivar' }, { estado: 'RETIRED', texto: 'Retirar' }],
  RETIRED: [],
};

export function PoliticasTab({ client, proyecto, permisos, usuario, expirada }: Props) {
  const [filtro, setFiltro] = useState<FiltroPoliticas>({});
  const [texto, setTexto] = useState('');
  const [pagina, setPagina] = useState(1);
  const [creando, setCreando] = useState(false);
  const clave = `politicas:${proyecto}:${pagina}:${filtro.q ?? ''}:${filtro.status ?? ''}:${filtro.category ?? ''}`;
  const { carga, recargar, setCarga } = useCarga(clave, s => client.politicas(proyecto, filtro, pagina, s), expirada);
  const filtrar = (cambio: FiltroPoliticas) => { setFiltro(f => ({ ...f, ...cambio })); setPagina(1); };
  const reemplazar = (p: Politica) => setCarga(c => c.estado === 'listo' ? { estado: 'listo', datos: { ...c.datos, items: c.datos.items.map(x => x.id === p.id ? p : x) } } : c);

  return (
    <div className="flex flex-col gap-5">
      {permisos.has(PERMISOS.politicasCrear) && creando
        ? <NuevaPoliticaCard client={client} proyecto={proyecto} usuario={usuario} cerrar={() => setCreando(false)} creada={() => { setCreando(false); setPagina(1); recargar(); }} />
        : null}
      <Card>
        <CardHeader>
          <CardTitle role="heading" aria-level={2}>Políticas del proyecto</CardTitle>
          <CardDescription>Reglas de gobierno que se aplican a los activos asociados.</CardDescription>
          {permisos.has(PERMISOS.politicasCrear) && !creando
            ? <CardAction><Iman><Button size="sm" onClick={() => setCreando(true)}><Plus aria-hidden="true" />Nueva política</Button></Iman></CardAction> : null}
        </CardHeader>
        <CardContent>
          <form className="flex flex-wrap items-end gap-3" role="search" onSubmit={e => { e.preventDefault(); filtrar({ q: texto.trim() || undefined }); }}>
            <Field className="w-full sm:w-auto sm:min-w-56 sm:flex-1">
              <FieldLabel htmlFor="m3-buscar">Buscar por nombre</FieldLabel>
              <Input id="m3-buscar" value={texto} maxLength={100} onChange={e => setTexto(e.target.value)} placeholder="Datos personales" />
            </Field>
            <Select items={OPCIONES_ESTADO} value={filtro.status ?? TODAS} onValueChange={v => filtrar({ status: v === TODAS ? undefined : v as EstadoPolitica })}>
              <SelectTrigger aria-label="Filtrar por estado" className="w-full sm:w-44"><SelectValue /></SelectTrigger>
              <SelectContent>{OPCIONES_ESTADO.map(o => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
            </Select>
            <Select items={OPCIONES_CATEGORIA} value={filtro.category ?? TODAS} onValueChange={v => filtrar({ category: v === TODAS ? undefined : v as Categoria })}>
              <SelectTrigger aria-label="Filtrar por categoría" className="w-full sm:w-48"><SelectValue /></SelectTrigger>
              <SelectContent>{OPCIONES_CATEGORIA.map(o => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
            </Select>
            <Button type="submit" variant="outline" className="w-full sm:w-auto">Buscar</Button>
          </form>
        </CardContent>
      </Card>
      {carga.estado === 'cargando' ? <Card><CardContent><Cargando filas={5} etiqueta="Cargando políticas" /></CardContent></Card>
        : carga.estado === 'error' ? <Fallo error={carga.error} reintentar={recargar} />
        : carga.datos.items.length === 0 ? <Card><Vacio titulo="Sin políticas con estos filtros">Cambia los filtros o crea la primera política del proyecto.</Vacio></Card>
        : <Aparecer>
            <ul className="grid items-start gap-5 lg:grid-cols-2">{carga.datos.items.map(p => (
              <TarjetaPolitica key={p.id} politica={p} client={client} proyecto={proyecto} permisos={permisos} cambiada={reemplazar} expirada={expirada} />))}
            </ul>
            <Paginacion pagina={pagina} hayMas={carga.datos.hasNext} cambiar={setPagina} />
          </Aparecer>}
    </div>
  );
}

function TarjetaPolitica({ politica, client, proyecto, permisos, cambiada, expirada }: {
  politica: Politica; client: GobiernoClient; proyecto: string; permisos: ReadonlySet<string>; cambiada(p: Politica): void; expirada(): void;
}) {
  const puedeCambiar = permisos.has(PERMISOS.politicasCicloVida);
  const detalleId = useId();
  const [abierta, setAbierta] = useState(false);
  const [destino, setDestino] = useState<EstadoPolitica | null>(null);
  const [motivo, setMotivo] = useState('');
  const [error, setError] = useState('');
  const [enviando, setEnviando] = useState(false);
  async function confirmar() {
    if (!destino) return;
    if (!motivo.trim()) { setError('Indica el motivo del cambio'); return; }
    setEnviando(true);
    try {
      const p = await client.cambiarEstado(proyecto, politica, destino, motivo.trim());
      cambiada(p); setDestino(null); setMotivo('');
      toast.add({ type: 'success', title: 'Estado actualizado', description: `${p.name}: ${ESTADO_POLITICA[p.status].texto.toLowerCase()}.` });
    } catch (e) {
      toast.add({ type: 'error', title: 'No se pudo cambiar el estado', description: e instanceof ApiError && e.status === 412 ? 'Otra persona cambió la política. Actualiza la lista y vuelve a intentarlo.' : message(e) });
    } finally { setEnviando(false); }
  }
  const siguientes = puedeCambiar && !destino ? SIGUIENTES[politica.status] : [];
  return (
    <li className="rise flex min-w-0 flex-col gap-5 rounded-2xl bg-card p-5 shadow-card sm:p-6">
      <div className="flex items-start gap-4">
        <div className="min-w-0 flex-1">
          <p className="text-base leading-snug font-semibold tracking-[-0.01em] text-balance text-brand">{politica.name}</p>
          <p className="mt-0.5 text-sm text-muted-foreground">{CATEGORIA[politica.category]}</p>
        </div>
        <Insignia tono={ESTADO_POLITICA[politica.status].tono}>{ESTADO_POLITICA[politica.status].texto}</Insignia>
        <Button size="xs" variant="ghost" className="ml-auto" aria-expanded={abierta} aria-controls={abierta ? detalleId : undefined} onClick={() => setAbierta(a => !a)}>
          {abierta ? 'Ocultar detalle' : 'Ver detalle'}<ChevronDown aria-hidden="true" className={cn('transition-transform', abierta && 'rotate-180')} />
        </Button>
      </div>
      <div className="flex min-h-9 flex-wrap items-center justify-between gap-x-4 gap-y-3">
        <p className="text-sm text-muted-foreground"><span className="font-semibold text-foreground">{plural(politica.rules.length, 'regla')} · {plural(politica.asset_ids.length, 'activo')}</span>
          <span className="block text-xs">Actualizada {formatoFecha(politica.updated_at)}</span></p>
        {siguientes.length ? <div className="flex gap-2">{siguientes.map(s => <Button key={s.estado} size="sm" variant="outline" onClick={() => { setDestino(s.estado); setError(''); }}>{s.texto}</Button>)}</div> : null}
      </div>
      {destino
        ? <div className="flex flex-wrap items-end gap-3 rounded-xl bg-raised p-4 sm:p-5">
            <Field className="w-full sm:w-auto sm:flex-1" data-invalid={error ? true : undefined}>
              <FieldLabel htmlFor={`m3-motivo-${politica.id}`}>Motivo para {ESTADO_POLITICA[destino].texto.toLowerCase()}</FieldLabel>
              <Input id={`m3-motivo-${politica.id}`} value={motivo} maxLength={500} autoFocus aria-invalid={error ? true : undefined} aria-describedby={error ? `m3-motivo-error-${politica.id}` : undefined}
                onChange={e => { setMotivo(e.target.value); setError(''); }} />
            </Field>
            <Button onClick={() => void confirmar()} disabled={enviando}>{enviando ? 'Guardando…' : 'Confirmar'}</Button>
            <Button variant="ghost" onClick={() => { setDestino(null); setMotivo(''); setError(''); }}>Cancelar</Button>
            {error ? <FieldError id={`m3-motivo-error-${politica.id}`} className="w-full">{error}</FieldError> : null}
          </div>
        : null}
      {abierta ? <DetallePolitica id={detalleId} politica={politica} client={client} proyecto={proyecto} permisos={permisos} cambiada={cambiada} expirada={expirada} /> : null}
    </li>
  );
}

type FormPolitica = z.input<typeof esquemaPolitica>;

function NuevaPoliticaCard({ client, proyecto, usuario, cerrar, creada }: { client: GobiernoClient; proyecto: string; usuario: string; cerrar(): void; creada(): void }) {
  const form = useForm<FormPolitica>({ resolver: zodResolver(esquemaPolitica), mode: 'onChange', defaultValues: { name: '', description: '', category: undefined, owner_id: usuario } });
  async function enviar(datos: FormPolitica) {
    const v = esquemaPolitica.parse(datos);
    try {
      const p = await client.crearPolitica(proyecto, { name: v.name, description: v.description || null, category: v.category, owner_id: v.owner_id });
      toast.add({ type: 'success', title: 'Política creada', description: `${p.name} quedó en borrador.` });
      creada();
    } catch (e) {
      const detalle = e instanceof ApiError && e.status === 409 ? 'Ya existe una política con ese nombre en el proyecto.'
        : e instanceof ApiError && e.status === 422 ? 'Revisa los datos: el responsable debe tener una función vigente en el proyecto.' : message(e);
      toast.add({ type: 'error', title: 'No se pudo crear la política', description: detalle });
    }
  }
  return (
    <Aparecer>
      <Card>
        <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,2.2fr)] lg:gap-4">
        <CardHeader><CardTitle role="heading" aria-level={2}>Nueva política</CardTitle><CardDescription>Se crea en borrador; actívala cuando tenga reglas y activos.</CardDescription></CardHeader>
        <CardContent>
          <form onSubmit={form.handleSubmit(enviar)} noValidate>
            <FieldGroup className="grid items-start gap-x-5 gap-y-6 sm:grid-cols-2">
              <Controller name="name" control={form.control} render={({ field, fieldState }) => (
                <Field className="sm:col-span-2" data-invalid={fieldState.invalid || undefined}>
                  <FieldLabel htmlFor="m3-nombre">Nombre</FieldLabel>
                  <Input {...field} id="m3-nombre" placeholder="Datos personales protegidos" aria-invalid={fieldState.invalid || undefined} />
                  {fieldState.error ? <FieldError>{fieldState.error.message}</FieldError> : null}
                </Field>)} />
              <Controller name="description" control={form.control} render={({ field, fieldState }) => (
                <Field className="sm:col-span-2" data-invalid={fieldState.invalid || undefined}>
                  <FieldLabel htmlFor="m3-descripcion">Descripción (opcional)</FieldLabel>
                  <Input {...field} id="m3-descripcion" placeholder="Activos con información de clientes" aria-invalid={fieldState.invalid || undefined} />
                  {fieldState.error ? <FieldError>{fieldState.error.message}</FieldError> : null}
                </Field>)} />
              <Controller name="category" control={form.control} render={({ field, fieldState }) => (
                <Field data-invalid={fieldState.invalid || undefined}>
                  <FieldLabel htmlFor="m3-categoria">Categoría</FieldLabel>
                  <Select items={CATEGORIAS.map(c => ({ value: c, label: CATEGORIA[c] }))} value={field.value ?? null} onValueChange={field.onChange}>
                    <SelectTrigger id="m3-categoria" className="w-full" aria-invalid={fieldState.invalid || undefined}><SelectValue placeholder="Elige una categoría" /></SelectTrigger>
                    <SelectContent>{CATEGORIAS.map(c => <SelectItem key={c} value={c}>{CATEGORIA[c]}</SelectItem>)}</SelectContent>
                  </Select>
                  {fieldState.error ? <FieldError>{fieldState.error.message}</FieldError> : null}
                </Field>)} />
              <Controller name="owner_id" control={form.control} render={({ field, fieldState }) => (
                <Field data-invalid={fieldState.invalid || undefined}>
                  <FieldLabel htmlFor="m3-responsable">Responsable</FieldLabel>
                  <Input {...field} id="m3-responsable" spellCheck={false} aria-invalid={fieldState.invalid || undefined} />
                  <FieldDescription>Por defecto, tú. Debe tener una función vigente en el proyecto.</FieldDescription>
                  {fieldState.error ? <FieldError>{fieldState.error.message}</FieldError> : null}
                </Field>)} />
              <div className="flex flex-row-reverse justify-start gap-2 sm:col-span-2">
                <Button type="submit" disabled={form.formState.isSubmitting}>{form.formState.isSubmitting ? 'Creando…' : 'Crear política'}</Button>
                <Button type="button" variant="ghost" onClick={cerrar}>Cancelar</Button>
              </div>
            </FieldGroup>
          </form>
        </CardContent>
        </div>
      </Card>
    </Aparecer>
  );
}
