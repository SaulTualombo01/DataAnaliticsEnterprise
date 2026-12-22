import { useState } from 'react';
import type { FormEvent } from 'react';
import { zodResolver } from '@hookform/resolvers/zod';
import { Controller, useForm } from 'react-hook-form';
import { z } from 'zod';
import { ArrowRight, Pencil, ShieldCheck } from 'lucide-react';

import { Button } from '@/components/ui/button';
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Field, FieldError, FieldGroup, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { toast } from '@/components/ui/toast';
import { UUID, message } from '@/shared/errors';
import { Aparecer, Cargando, Fallo, Insignia, Paginacion, Vacio } from './comunes';
import { ACCIONES, CLASIFICACION, CUMPLIMIENTO, MOTIVO, RESULTADO, corto, formatoFecha } from './etiquetas';
import { useCarga } from './useCarga';
import type { Clasificacion, Ficha, GobiernoClient, Resumen } from './tipos';
import { CLASIFICACIONES, PERMISOS } from './tipos';
import { Versiones } from './Versiones';

type Props = { client: GobiernoClient; proyecto: string; permisos: ReadonlySet<string>; usuario: string; expirada(): void; activoInicial?: string };

export function ActivoTab({ client, proyecto, permisos, usuario, expirada, activoInicial = '' }: Props) {
  const [activo, setActivo] = useState(activoInicial);
  const [invalido, setInvalido] = useState(false);
  function abrir(evento: FormEvent<HTMLFormElement>) {
    evento.preventDefault();
    const valor = String(new FormData(evento.currentTarget).get('activo') || '').trim().toLowerCase();
    if (!UUID.test(valor)) { setInvalido(true); return; }
    setInvalido(false); setActivo(valor);
  }
  return (
    <div className="flex flex-col gap-4">
      <form className="flex flex-wrap items-end gap-2" onSubmit={abrir} noValidate>
        <Field className="min-w-64 flex-1" data-invalid={invalido || undefined}>
          <FieldLabel htmlFor="m3-activo">Identificador del activo</FieldLabel>
          <Input id="m3-activo" name="activo" defaultValue={activoInicial} spellCheck={false} placeholder="f5671a70-c3d1-58ad-b14d-5ec5501146bc"
            aria-invalid={invalido || undefined} aria-describedby={invalido ? 'm3-activo-error' : undefined} onChange={() => setInvalido(false)} />
          {invalido ? <FieldError id="m3-activo-error">Introduce un UUID en minúsculas, como el que muestra el catálogo.</FieldError> : null}
        </Field>
        <Button type="submit">Abrir activo</Button>
      </form>
      {activo
        ? <DetalleActivo key={activo} client={client} proyecto={proyecto} activo={activo} permisos={permisos} usuario={usuario} expirada={expirada} />
        : <Vacio titulo="Abre un activo para ver su gobierno">Verás su cumplimiento, ficha, políticas, linaje e historial.</Vacio>}
    </div>
  );
}

function DetalleActivo({ client, proyecto, activo, permisos, usuario, expirada }: Omit<Props, 'activoInicial'> & { activo: string }) {
  const { carga, recargar, setCarga } = useCarga<Resumen>(`resumen:${proyecto}:${activo}`, s => client.resumen(proyecto, activo, s), expirada);
  const [evaluando, setEvaluando] = useState(false);
  const [historial, setHistorial] = useState(0);
  if (carga.estado === 'cargando') return <Cargando filas={6} etiqueta="Cargando el gobierno del activo" />;
  if (carga.estado === 'error') return <Fallo error={carga.error} reintentar={recargar} />;
  const r = carga.datos;
  const sinPermiso = (s: Resumen['unauthorized_sections'][number]) => r.unauthorized_sections.includes(s);
  const aplicables = r.policies.filter(p => p.applicable);
  const actualizar = (cambio: Partial<Resumen>) => { setCarga({ estado: 'listo', datos: { ...r, ...cambio } }); setHistorial(n => n + 1); };

  async function evaluar() {
    setEvaluando(true);
    try {
      const e = await client.evaluar(proyecto, activo);
      actualizar({ latest_compliance: e });
      toast.add({ type: 'success', title: 'Cumplimiento evaluado', description: `Resultado: ${CUMPLIMIENTO[e.status].texto.toLowerCase()}.` });
    } catch (error) { toast.add({ type: 'error', title: 'No se pudo evaluar', description: message(error) }); }
    finally { setEvaluando(false); }
  }

  return (
    <Aparecer className="flex flex-col gap-4">
      <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
        <Indicador titulo="Cumplimiento" bloqueado={sinPermiso('CUMPLIMIENTO')}>
          {r.latest_compliance ? <Insignia tono={CUMPLIMIENTO[r.latest_compliance.status].tono}>{CUMPLIMIENTO[r.latest_compliance.status].texto}</Insignia> : 'Sin evaluar'}
        </Indicador>
        <Indicador titulo="Clasificación" bloqueado={sinPermiso('FICHA')}>
          {r.governance_profile?.classification ? CLASIFICACION[r.governance_profile.classification] : 'Sin definir'}
        </Indicador>
        <Indicador titulo="Responsable" bloqueado={sinPermiso('FICHA')}>
          {r.governance_profile?.owner_id ? (r.governance_profile.owner_id === usuario ? 'Tú' : corto(r.governance_profile.owner_id)) : 'Sin definir'}
        </Indicador>
        <Indicador titulo="Políticas aplicables" bloqueado={sinPermiso('POLITICAS')}>{aplicables.length}</Indicador>
      </div>

      <div className="grid gap-4 lg:grid-cols-2">
        <Card size="sm">
          <CardHeader>
            <CardTitle>Resultado por política</CardTitle>
            <CardDescription>{r.latest_compliance ? `Última evaluación: ${formatoFecha(r.latest_compliance.evaluated_at)}` : 'Aún no se evaluó este activo.'}</CardDescription>
            {permisos.has(PERMISOS.evaluar) && !sinPermiso('CUMPLIMIENTO')
              ? <CardAction><Button size="sm" variant="outline" onClick={() => void evaluar()} disabled={evaluando}><ShieldCheck aria-hidden="true" />{evaluando ? 'Evaluando…' : 'Evaluar ahora'}</Button></CardAction>
              : null}
          </CardHeader>
          <CardContent>
            {sinPermiso('CUMPLIMIENTO') ? <SinAcceso />
              : !r.latest_compliance?.policies.length ? <p className="text-sm text-muted-foreground">No hay políticas activas asociadas a este activo.</p>
              : <ul className="divide-y text-sm">{r.latest_compliance.policies.map(p => (
                  <li key={p.policy_id} className="flex items-start justify-between gap-3 py-2">
                    <span><span className="font-medium">{p.policy_name}</span>
                      {p.rules.filter(x => x.status !== 'COMPLIANT').map(x => <span key={x.rule_id} className="block text-xs text-muted-foreground">{MOTIVO[x.reason ?? ''] ?? x.reason}</span>)}
                    </span>
                    <Insignia tono={CUMPLIMIENTO[p.status].tono}>{CUMPLIMIENTO[p.status].texto}</Insignia>
                  </li>))}
                </ul>}
          </CardContent>
        </Card>

        <Card size="sm">
          <CardHeader><CardTitle>Linaje directo</CardTitle><CardDescription>De dónde viene el activo y a qué alimenta.</CardDescription></CardHeader>
          <CardContent>{sinPermiso('LINAJE') ? <SinAcceso /> : <Linaje resumen={r} />}</CardContent>
        </Card>
      </div>

      <FichaCard client={client} proyecto={proyecto} activo={activo} ficha={r.governance_profile} bloqueada={sinPermiso('FICHA')}
        editable={permisos.has(PERMISOS.fichaActualizar)} usuario={usuario} guardada={f => actualizar({ governance_profile: f })} expirada={expirada} />

      {permisos.has(PERMISOS.resumen) && permisos.has(PERMISOS.auditoria)
        ? <Historial key={historial} client={client} proyecto={proyecto} activo={activo} expirada={expirada} />
        : null}
    </Aparecer>
  );
}

function Indicador({ titulo, bloqueado, children }: { titulo: string; bloqueado: boolean; children: React.ReactNode }) {
  return (
    <div className="rounded-lg bg-muted/60 p-3">
      <p className="text-xs text-muted-foreground">{titulo}</p>
      <p className="mt-1 text-lg font-medium">{bloqueado ? <span className="text-sm text-muted-foreground">Sin permiso</span> : children}</p>
    </div>
  );
}

function SinAcceso() {
  return <p className="text-sm text-muted-foreground">Tu función en este proyecto no permite ver esta sección.</p>;
}

function Linaje({ resumen }: { resumen: Resumen }) {
  const g = resumen.direct_lineage;
  if (!g || g.relations.length === 0) return <p className="text-sm text-muted-foreground">No hay relaciones de linaje registradas.</p>;
  const origenes = g.relations.filter(x => x.target_asset_id === resumen.asset_id);
  const destinos = g.relations.filter(x => x.origin_asset_id === resumen.asset_id);
  const Nodo = ({ id, principal }: { id: string; principal?: boolean }) => (
    <span className={principal ? 'rounded-md border-2 border-primary px-2 py-1 font-mono text-xs' : 'rounded-md border px-2 py-1 font-mono text-xs'} title={id}>{corto(id)}</span>
  );
  return (
    <div className="flex flex-wrap items-center gap-2 text-sm" aria-label="Linaje directo del activo">
      <div className="flex flex-col gap-1">{origenes.length ? origenes.map(x => <Nodo key={x.id} id={x.origin_asset_id} />) : <span className="text-xs text-muted-foreground">Sin orígenes</span>}</div>
      <ArrowRight className="size-4 text-muted-foreground" aria-hidden="true" />
      <Nodo id={resumen.asset_id} principal />
      <ArrowRight className="size-4 text-muted-foreground" aria-hidden="true" />
      <div className="flex flex-col gap-1">{destinos.length ? destinos.map(x => <Nodo key={x.id} id={x.target_asset_id} />) : <span className="text-xs text-muted-foreground">Sin destinos</span>}</div>
    </div>
  );
}

const esquemaFicha = z.object({
  owner_id: z.string().trim().toLowerCase().refine(v => v === '' || UUID.test(v), 'Introduce el UUID del responsable o déjalo vacío'),
  classification: z.enum([...CLASIFICACIONES, 'NINGUNA']),
  reason: z.string().trim().min(1, 'Indica el motivo del cambio').max(500, 'El motivo admite hasta 500 caracteres'),
});
type FormFicha = z.input<typeof esquemaFicha>;
const OPCIONES_CLASIFICACION = [{ value: 'NINGUNA', label: 'Sin definir' }, ...CLASIFICACIONES.map(c => ({ value: c, label: CLASIFICACION[c] }))];

function FichaCard({ client, proyecto, activo, ficha, bloqueada, editable, usuario, guardada, expirada }: {
  client: GobiernoClient; proyecto: string; activo: string; ficha: Ficha | null; bloqueada: boolean; editable: boolean; usuario: string;
  guardada(f: Ficha): void; expirada(): void;
}) {
  const [editando, setEditando] = useState(false);
  const form = useForm<FormFicha>({
    resolver: zodResolver(esquemaFicha), mode: 'onChange',
    values: { owner_id: ficha?.owner_id ?? '', classification: ficha?.classification ?? 'NINGUNA', reason: '' },
  });
  async function guardar(datos: FormFicha) {
    const v = esquemaFicha.parse(datos);
    try {
      const f = await client.guardarFicha(proyecto, activo, ficha?.revision ?? null, {
        owner_id: v.owner_id || null, classification: v.classification === 'NINGUNA' ? null : v.classification as Clasificacion, reason: v.reason,
      });
      guardada(f); setEditando(false);
      toast.add({ type: 'success', title: 'Ficha guardada', description: 'Se registró una nueva versión de la ficha.' });
    } catch (error) {
      toast.add({ type: 'error', title: 'No se pudo guardar la ficha', description: message(error) });
    }
  }
  return (
    <Card size="sm">
      <CardHeader>
        <CardTitle>Ficha de gobierno</CardTitle>
        <CardDescription>Responsable del dato y clasificación formal{ficha ? ` · revisión ${ficha.revision}` : ''}.</CardDescription>
        {editable && !bloqueada && !editando ? <CardAction><Button size="sm" variant="outline" onClick={() => setEditando(true)}><Pencil aria-hidden="true" />Editar ficha</Button></CardAction> : null}
      </CardHeader>
      <CardContent>
        {bloqueada ? <SinAcceso />
          : !editando ? (
            <dl className="grid grid-cols-2 gap-2 text-sm">
              <dt className="text-muted-foreground">Responsable</dt><dd className="font-mono text-xs">{ficha?.owner_id ?? 'Sin definir'}</dd>
              <dt className="text-muted-foreground">Clasificación</dt><dd>{ficha?.classification ? CLASIFICACION[ficha.classification] : 'Sin definir'}</dd>
              <dt className="text-muted-foreground">Actualizada</dt><dd>{ficha ? formatoFecha(ficha.updated_at) : '—'}</dd>
            </dl>)
          : (
            <form onSubmit={form.handleSubmit(guardar)} noValidate>
              <FieldGroup className="gap-4">
                <Controller name="owner_id" control={form.control} render={({ field, fieldState }) => (
                  <Field data-invalid={fieldState.invalid || undefined}>
                    <FieldLabel htmlFor="m3-owner">Responsable (UUID de un participante del proyecto)</FieldLabel>
                    <div className="flex gap-2">
                      <Input {...field} id="m3-owner" spellCheck={false} aria-invalid={fieldState.invalid || undefined} />
                      <Button type="button" variant="outline" onClick={() => form.setValue('owner_id', usuario, { shouldValidate: true })}>Asignarme</Button>
                    </div>
                    {fieldState.error ? <FieldError>{fieldState.error.message}</FieldError> : null}
                  </Field>)} />
                <Controller name="classification" control={form.control} render={({ field }) => (
                  <Field>
                    <FieldLabel htmlFor="m3-clasificacion">Clasificación</FieldLabel>
                    <Select items={OPCIONES_CLASIFICACION} value={field.value} onValueChange={v => field.onChange(v)}>
                      <SelectTrigger id="m3-clasificacion" className="w-56"><SelectValue /></SelectTrigger>
                      <SelectContent>
                        {OPCIONES_CLASIFICACION.map(o => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}
                      </SelectContent>
                    </Select>
                  </Field>)} />
                <Controller name="reason" control={form.control} render={({ field, fieldState }) => (
                  <Field data-invalid={fieldState.invalid || undefined}>
                    <FieldLabel htmlFor="m3-motivo-ficha">Motivo del cambio</FieldLabel>
                    <Input {...field} id="m3-motivo-ficha" placeholder="Revisión trimestral de datos personales" aria-invalid={fieldState.invalid || undefined} />
                    {fieldState.error ? <FieldError>{fieldState.error.message}</FieldError> : null}
                  </Field>)} />
                <div className="flex gap-2">
                  <Button type="submit" disabled={form.formState.isSubmitting}>{form.formState.isSubmitting ? 'Guardando…' : 'Guardar ficha'}</Button>
                  <Button type="button" variant="ghost" onClick={() => { form.reset(); setEditando(false); }}>Cancelar</Button>
                </div>
              </FieldGroup>
            </form>)}
        {ficha && !bloqueada && !editando
          ? <div className="mt-4 border-t pt-3"><Versiones client={client} proyecto={proyecto} tipo="gobierno.ficha_activo" recurso={activo} vigente={ficha.current_version_id} expirada={expirada} /></div>
          : null}
      </CardContent>
    </Card>
  );
}

function Historial({ client, proyecto, activo, expirada }: { client: GobiernoClient; proyecto: string; activo: string; expirada(): void }) {
  const [pagina, setPagina] = useState(1);
  const { carga, recargar } = useCarga(`historial:${proyecto}:${activo}:${pagina}`, s => client.historial(proyecto, activo, pagina, s), expirada);
  return (
    <Card size="sm">
      <CardHeader><CardTitle>Historial del activo</CardTitle><CardDescription>Eventos de todos los módulos sobre este activo, del más reciente al más antiguo.</CardDescription></CardHeader>
      <CardContent>
        {carga.estado === 'cargando' ? <Cargando etiqueta="Cargando el historial" />
          : carga.estado === 'error' ? <Fallo error={carga.error} reintentar={recargar} />
          : carga.datos.items.length === 0 ? <p className="text-sm text-muted-foreground">Todavía no hay eventos para este activo.</p>
          : <>
              <ol className="divide-y text-sm">{carga.datos.items.map(e => (
                <li key={e.event.id} className="flex flex-wrap items-center gap-x-3 gap-y-1 py-2">
                  <time className="w-32 text-xs text-muted-foreground" dateTime={e.event.occurred_at}>{formatoFecha(e.event.occurred_at)}</time>
                  <span className="flex-1">{ACCIONES[e.event.action] ?? e.event.action}</span>
                  {e.event.outcome !== 'SUCCESS' ? <Insignia tono={RESULTADO[e.event.outcome].tono}>{RESULTADO[e.event.outcome].texto}</Insignia> : null}
                  {e.created_version ? <Insignia tono="info">Nueva versión</Insignia> : null}
                </li>))}
              </ol>
              <Paginacion pagina={pagina} hayMas={carga.datos.hasNext} cambiar={setPagina} />
            </>}
      </CardContent>
    </Card>
  );
}
