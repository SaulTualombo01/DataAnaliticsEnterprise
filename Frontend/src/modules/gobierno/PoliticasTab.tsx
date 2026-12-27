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
import { cn } from '@/lib/utils';
import { Aparecer, Cargando, Fallo, Insignia, Paginacion, Vacio } from './comunes';
import { DetallePolitica } from './DetallePolitica';
import { esquemaPolitica } from './esquemas';
import { CATEGORIA, ESTADO_POLITICA, formatoFecha } from './etiquetas';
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
    <div className="flex flex-col gap-4">
      {permisos.has(PERMISOS.politicasCrear) && creando
        ? <NuevaPoliticaCard client={client} proyecto={proyecto} usuario={usuario} cerrar={() => setCreando(false)} creada={() => { setCreando(false); setPagina(1); recargar(); }} />
        : null}
      <Card size="sm">
        <CardHeader>
          <CardTitle>Políticas del proyecto</CardTitle>
          <CardDescription>Reglas de gobierno que se aplican a los activos asociados.</CardDescription>
          {permisos.has(PERMISOS.politicasCrear) && !creando
            ? <CardAction><Button size="sm" onClick={() => setCreando(true)}><Plus aria-hidden="true" />Nueva política</Button></CardAction> : null}
        </CardHeader>
        <CardContent className="flex flex-col gap-3">
          <form className="flex flex-wrap items-end gap-2" role="search" onSubmit={e => { e.preventDefault(); filtrar({ q: texto.trim() || undefined }); }}>
            <Field className="min-w-48 flex-1">
              <FieldLabel htmlFor="m3-buscar">Buscar por nombre</FieldLabel>
              <Input id="m3-buscar" value={texto} maxLength={100} onChange={e => setTexto(e.target.value)} placeholder="Datos personales" />
            </Field>
            <Select items={OPCIONES_ESTADO} value={filtro.status ?? TODAS} onValueChange={v => filtrar({ status: v === TODAS ? undefined : v as EstadoPolitica })}>
              <SelectTrigger aria-label="Filtrar por estado" className="w-44"><SelectValue /></SelectTrigger>
              <SelectContent>{OPCIONES_ESTADO.map(o => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
            </Select>
            <Select items={OPCIONES_CATEGORIA} value={filtro.category ?? TODAS} onValueChange={v => filtrar({ category: v === TODAS ? undefined : v as Categoria })}>
              <SelectTrigger aria-label="Filtrar por categoría" className="w-48"><SelectValue /></SelectTrigger>
              <SelectContent>{OPCIONES_CATEGORIA.map(o => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
            </Select>
            <Button type="submit" variant="outline">Buscar</Button>
          </form>
          {carga.estado === 'cargando' ? <Cargando filas={5} etiqueta="Cargando políticas" />
            : carga.estado === 'error' ? <Fallo error={carga.error} reintentar={recargar} />
            : carga.datos.items.length === 0 ? <Vacio titulo="Sin políticas con estos filtros">Cambia los filtros o crea la primera política del proyecto.</Vacio>
            : <Aparecer>
                <ul className="divide-y">{carga.datos.items.map(p => (
                  <FilaPolitica key={p.id} politica={p} client={client} proyecto={proyecto} permisos={permisos} cambiada={reemplazar} expirada={expirada} />))}
                </ul>
                <Paginacion pagina={pagina} hayMas={carga.datos.hasNext} cambiar={setPagina} />
              </Aparecer>}
        </CardContent>
      </Card>
    </div>
  );
}

function FilaPolitica({ politica, client, proyecto, permisos, cambiada, expirada }: {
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
  return (
    <li className="flex flex-col gap-2 py-3">
      <div className="flex flex-wrap items-center gap-2">
        <span className="basis-full font-medium sm:flex-1 sm:basis-auto">{politica.name}</span>
        <Insignia tono="neutro">{CATEGORIA[politica.category]}</Insignia>
        <Insignia tono={ESTADO_POLITICA[politica.status].tono}>{ESTADO_POLITICA[politica.status].texto}</Insignia>
        <Button size="xs" variant="ghost" className="ml-auto" aria-expanded={abierta} aria-controls={abierta ? detalleId : undefined} onClick={() => setAbierta(a => !a)}>
          {abierta ? 'Ocultar detalle' : 'Ver detalle'}<ChevronDown aria-hidden="true" className={cn('transition-transform', abierta && 'rotate-180')} />
        </Button>
      </div>
      <p className="text-xs text-muted-foreground">
        {politica.rules.length} {politica.rules.length === 1 ? 'regla' : 'reglas'} · {politica.asset_ids.length} {politica.asset_ids.length === 1 ? 'activo' : 'activos'} · actualizada {formatoFecha(politica.updated_at)}
      </p>
      {puedeCambiar && SIGUIENTES[politica.status].length && !destino
        ? <div className="flex gap-2">{SIGUIENTES[politica.status].map(s => <Button key={s.estado} size="xs" variant="outline" onClick={() => { setDestino(s.estado); setError(''); }}>{s.texto}</Button>)}</div>
        : null}
      {destino
        ? <div className="flex flex-wrap items-end gap-2">
            <Field className="min-w-56 flex-1" data-invalid={error ? true : undefined}>
              <FieldLabel htmlFor={`m3-motivo-${politica.id}`}>Motivo para {ESTADO_POLITICA[destino].texto.toLowerCase()}</FieldLabel>
              <Input id={`m3-motivo-${politica.id}`} value={motivo} maxLength={500} autoFocus aria-invalid={error ? true : undefined}
                onChange={e => { setMotivo(e.target.value); setError(''); }} />
              {error ? <FieldError>{error}</FieldError> : null}
            </Field>
            <Button size="sm" onClick={() => void confirmar()} disabled={enviando}>{enviando ? 'Guardando…' : 'Confirmar'}</Button>
            <Button size="sm" variant="ghost" onClick={() => { setDestino(null); setMotivo(''); setError(''); }}>Cancelar</Button>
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
      <Card size="sm">
        <CardHeader><CardTitle>Nueva política</CardTitle><CardDescription>Se crea en borrador; actívala cuando tenga reglas y activos.</CardDescription></CardHeader>
        <CardContent>
          <form onSubmit={form.handleSubmit(enviar)} noValidate>
            <FieldGroup className="gap-4">
              <Controller name="name" control={form.control} render={({ field, fieldState }) => (
                <Field data-invalid={fieldState.invalid || undefined}>
                  <FieldLabel htmlFor="m3-nombre">Nombre</FieldLabel>
                  <Input {...field} id="m3-nombre" placeholder="Datos personales protegidos" aria-invalid={fieldState.invalid || undefined} />
                  {fieldState.error ? <FieldError>{fieldState.error.message}</FieldError> : null}
                </Field>)} />
              <Controller name="description" control={form.control} render={({ field, fieldState }) => (
                <Field data-invalid={fieldState.invalid || undefined}>
                  <FieldLabel htmlFor="m3-descripcion">Descripción (opcional)</FieldLabel>
                  <Input {...field} id="m3-descripcion" placeholder="Activos con información de clientes" aria-invalid={fieldState.invalid || undefined} />
                  {fieldState.error ? <FieldError>{fieldState.error.message}</FieldError> : null}
                </Field>)} />
              <Controller name="category" control={form.control} render={({ field, fieldState }) => (
                <Field data-invalid={fieldState.invalid || undefined}>
                  <FieldLabel htmlFor="m3-categoria">Categoría</FieldLabel>
                  <Select items={CATEGORIAS.map(c => ({ value: c, label: CATEGORIA[c] }))} value={field.value ?? null} onValueChange={field.onChange}>
                    <SelectTrigger id="m3-categoria" className="w-56" aria-invalid={fieldState.invalid || undefined}><SelectValue placeholder="Elige una categoría" /></SelectTrigger>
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
              <div className="flex gap-2">
                <Button type="submit" disabled={form.formState.isSubmitting}>{form.formState.isSubmitting ? 'Creando…' : 'Crear política'}</Button>
                <Button type="button" variant="ghost" onClick={cerrar}>Cancelar</Button>
              </div>
            </FieldGroup>
          </form>
        </CardContent>
      </Card>
    </Aparecer>
  );
}
