import { useState } from 'react';
import type { CSSProperties, FormEvent } from 'react';
import { zodResolver } from '@hookform/resolvers/zod';
import { Controller, useForm } from 'react-hook-form';
import { z } from 'zod';
import { ArrowRight } from 'lucide-react';

import { Button } from '@/components/ui/button';
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Field, FieldError, FieldGroup, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { toast } from '@/components/ui/toast';
import { UUID, message } from '@/shared/errors';
import { Aparecer, Cargando, Fallo, Insignia, Paginacion, Vacio } from './comunes';
import { ACCIONES, CLASIFICACION, COLOR_PUNTO, CUMPLIMIENTO, MOTIVO, RESULTADO, claveDia, corto, diaLargo, formatoFecha, formatoHora, plural } from './etiquetas';
import { useCarga } from './useCarga';
import type { Clasificacion, EntradaCronologia, Evaluacion, Ficha, GobiernoClient, Resumen } from './tipos';
import { CLASIFICACIONES, PERMISOS } from './tipos';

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
    <div className="flex flex-col gap-5">
      <form onSubmit={abrir} noValidate>
        <Field data-invalid={invalido || undefined}>
          <FieldLabel htmlFor="m3-activo">Identificador del activo</FieldLabel>
          <div className="flex flex-col gap-3 sm:flex-row">
            <div className="min-w-0 flex-1">
              <Input id="m3-activo" name="activo" className="rounded-full px-5" autoComplete="off" defaultValue={activoInicial} spellCheck={false} placeholder="f5671a70-c3d1-58ad-b14d-5ec5501146bc"
                aria-invalid={invalido || undefined} aria-describedby={invalido ? 'm3-activo-error' : undefined} onChange={() => setInvalido(false)} />
            </div>
            <Button type="submit">Abrir activo</Button>
          </div>
          {invalido ? <FieldError id="m3-activo-error">Introduce un UUID en minúsculas, como el que muestra el catálogo.</FieldError> : null}
        </Field>
      </form>
      {activo
        ? <DetalleActivo key={activo} client={client} proyecto={proyecto} activo={activo} permisos={permisos} usuario={usuario} expirada={expirada} />
        : <Card><Vacio titulo="Abre un activo para ver su gobierno">Verás su cumplimiento, ficha, políticas, linaje e historial.</Vacio></Card>}
    </div>
  );
}

function DetalleActivo({ client, proyecto, activo, permisos, usuario, expirada }: Omit<Props, 'activoInicial'> & { activo: string }) {
  const { carga, recargar, setCarga } = useCarga<Resumen>(`resumen:${proyecto}:${activo}`, s => client.resumen(proyecto, activo, s), expirada);
  const [evaluando, setEvaluando] = useState(false);
  const [historial, setHistorial] = useState(0);
  if (carga.estado === 'cargando') return <Card><CardContent><Cargando filas={6} etiqueta="Cargando el gobierno del activo" /></CardContent></Card>;
  if (carga.estado === 'error') return <Fallo error={carga.error} reintentar={recargar} />;
  const r = carga.datos;
  const sinPermiso = (s: Resumen['unauthorized_sections'][number]) => r.unauthorized_sections.includes(s);
  const conHistorial = permisos.has(PERMISOS.resumen) && permisos.has(PERMISOS.auditoria);
  const aplicables = r.policies.filter(p => p.applicable).length;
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
    <Aparecer className="flex flex-col gap-5 lg:grid lg:grid-cols-[minmax(0,1.7fr)_minmax(0,1fr)] lg:items-start">
      <div className="flex flex-col gap-5 max-lg:contents">
        <Card>
          <CardHeader>
            <CardTitle role="heading" aria-level={2}>Cumplimiento</CardTitle>
            <CardDescription>{r.latest_compliance ? `Última evaluación: ${formatoFecha(r.latest_compliance.evaluated_at)}` : 'Aún no se evaluó este activo.'}</CardDescription>
            {permisos.has(PERMISOS.evaluar) && !sinPermiso('CUMPLIMIENTO')
              ? <CardAction><Button size="sm" variant="outline" onClick={() => void evaluar()} disabled={evaluando}>{evaluando ? 'Evaluando…' : 'Evaluar ahora'}</Button></CardAction>
              : null}
          </CardHeader>
          <CardContent>
            {sinPermiso('CUMPLIMIENTO') ? <SinAcceso /> : <Cumplimiento evaluacion={r.latest_compliance} aplicables={sinPermiso('POLITICAS') ? null : aplicables} />}
          </CardContent>
        </Card>
        {conHistorial ? <Historial className="max-lg:order-1" key={historial} client={client} proyecto={proyecto} activo={activo} expirada={expirada} /> : null}
      </div>
      <div className="flex flex-col gap-5 max-lg:contents">
        <FichaCard client={client} proyecto={proyecto} activo={activo} ficha={r.governance_profile} bloqueada={sinPermiso('FICHA')}
          editable={permisos.has(PERMISOS.fichaActualizar)} usuario={usuario} guardada={f => actualizar({ governance_profile: f })} />
        <Card>
          <CardHeader><CardTitle role="heading" aria-level={2}>Linaje directo</CardTitle><CardDescription>De dónde viene el activo y a qué alimenta.</CardDescription></CardHeader>
          <CardContent>{sinPermiso('LINAJE') ? <SinAcceso /> : <Linaje resumen={r} />}</CardContent>
        </Card>
      </div>
    </Aparecer>
  );
}

function Cumplimiento({ evaluacion, aplicables }: { evaluacion: Evaluacion | null; aplicables: number | null }) {
  const politicas = evaluacion?.policies ?? [];
  const cumplen = politicas.filter(p => p.status === 'COMPLIANT').length;
  const estado = evaluacion ? CUMPLIMIENTO[evaluacion.status] : null;
  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-col gap-5 ink-card rounded-2xl bg-card p-5 sm:p-6">
          <div>
            <p className="text-2xl leading-tight font-semibold tracking-[-0.02em] text-brand">{estado?.texto ?? 'Sin evaluar'}</p>
            <p className="text-sm text-muted-foreground">{politicas.length ? `${cumplen} de ${plural(politicas.length, 'política')} ${cumplen === 1 ? 'cumple' : 'cumplen'}`
              : aplicables === null ? 'Sin políticas evaluadas' : `${plural(aplicables, 'política')} ${aplicables === 1 ? 'aplicable' : 'aplicables'}`}</p>
          </div>
        {politicas.length ? <div className="flex gap-1.5" aria-hidden="true">{politicas.map((p, i) => <span key={p.policy_id} style={{ '--i': i } as CSSProperties} className={`grow h-2 flex-1 rounded-full ${COLOR_PUNTO[CUMPLIMIENTO[p.status].tono]}`} />)}</div> : null}
      </div>
      <div className="flex flex-col gap-3">
        <h3 className="text-sm font-semibold text-brand">Resultado por política</h3>
        {politicas.length === 0 ? <p className="text-sm text-muted-foreground">No hay políticas activas asociadas a este activo.</p>
          : <ul className="divide-y text-sm">{politicas.map(p => (
              <li key={p.policy_id} className="flex items-start justify-between gap-3 py-3.5 first:pt-1 last:pb-0">
                <span className="flex min-w-0 flex-col gap-0.5"><span className="font-medium">{p.policy_name}</span>
                  {p.rules.filter(x => x.status !== 'COMPLIANT').map(x => <span key={x.rule_id} className="block text-xs text-muted-foreground">{MOTIVO[x.reason ?? ''] ?? x.reason}</span>)}
                </span>
                <Insignia tono={CUMPLIMIENTO[p.status].tono}>{CUMPLIMIENTO[p.status].texto}</Insignia>
              </li>))}
            </ul>}
      </div>
    </div>
  );
}

function Dato({ titulo, children }: { titulo: string; children: React.ReactNode }) {
  return <div className="py-3.5 first:pt-0 last:pb-0"><dt className="text-xs text-muted-foreground">{titulo}</dt><dd className="mt-0.5 font-semibold">{children}</dd></div>;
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
    <span className={principal ? 'rounded-full bg-primary px-3 py-2 text-center font-mono text-xs font-semibold text-primary-foreground' : 'rounded-full bg-muted px-3 py-2 text-center font-mono text-xs'} title={id}>{corto(id)}</span>
  );
  return (
    <div className="grid grid-cols-[1fr_auto_1fr_auto_1fr] items-center gap-x-2 gap-y-2.5 text-center text-xs" role="group" aria-label="Linaje directo del activo">
      <span className="text-muted-foreground">Origen</span><span /><span className="font-semibold">Este activo</span><span /><span className="text-muted-foreground">Destino</span>
      <div className="flex flex-col gap-1.5">{origenes.length ? origenes.map(x => <Nodo key={x.id} id={x.origin_asset_id} />) : <span className="text-xs text-muted-foreground">Sin orígenes</span>}</div>
      <ArrowRight className="size-4 text-muted-foreground" aria-hidden="true" />
      <Nodo id={resumen.asset_id} principal />
      <ArrowRight className="size-4 text-muted-foreground" aria-hidden="true" />
      <div className="flex flex-col gap-1.5">{destinos.length ? destinos.map(x => <Nodo key={x.id} id={x.target_asset_id} />) : <span className="text-xs text-muted-foreground">Sin destinos</span>}</div>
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

function FichaCard({ client, proyecto, activo, ficha, bloqueada, editable, usuario, guardada }: {
  client: GobiernoClient; proyecto: string; activo: string; ficha: Ficha | null; bloqueada: boolean; editable: boolean; usuario: string; guardada(f: Ficha): void;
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
    <Card>
      <CardHeader>
        <CardTitle role="heading" aria-level={2}>Ficha de gobierno</CardTitle>
        <CardDescription>{ficha ? `Revisión ${ficha.revision}` : 'Todavía sin registrar'}</CardDescription>
        {editable && !bloqueada && !editando ? <CardAction><Button size="sm" variant="outline" onClick={() => setEditando(true)}>Editar ficha</Button></CardAction> : null}
      </CardHeader>
      <CardContent>
        {bloqueada ? <SinAcceso />
          : !editando ? (
            <dl className="divide-y text-sm">
              <Dato titulo="Clasificación">{ficha?.classification ? CLASIFICACION[ficha.classification] : 'Sin definir'}</Dato>
              <Dato titulo="Responsable">{!ficha?.owner_id ? 'Sin definir' : <>{ficha.owner_id === usuario ? 'Tú' : null}<span className="block font-mono text-xs leading-5 font-normal break-all">{ficha.owner_id}</span></>}</Dato>
              <Dato titulo="Actualizada"><span className="tabular-nums">{ficha ? formatoFecha(ficha.updated_at) : '—'}</span></Dato>
            </dl>)
          : (
            <form onSubmit={form.handleSubmit(guardar)} noValidate>
              <FieldGroup>
                <Controller name="owner_id" control={form.control} render={({ field, fieldState }) => (
                  <Field data-invalid={fieldState.invalid || undefined}>
                    <FieldLabel htmlFor="m3-owner">Responsable (UUID de un participante del proyecto)</FieldLabel>
                    <div className="flex flex-col items-start gap-2">
                      <Input {...field} id="m3-owner" spellCheck={false} aria-invalid={fieldState.invalid || undefined} />
                      <Button type="button" size="sm" variant="outline" onClick={() => form.setValue('owner_id', usuario, { shouldValidate: true })}>Asignarme</Button>
                    </div>
                    {fieldState.error ? <FieldError>{fieldState.error.message}</FieldError> : null}
                  </Field>)} />
                <Controller name="classification" control={form.control} render={({ field }) => (
                  <Field>
                    <FieldLabel htmlFor="m3-clasificacion">Clasificación</FieldLabel>
                    <Select items={OPCIONES_CLASIFICACION} value={field.value} onValueChange={v => field.onChange(v)}>
                      <SelectTrigger id="m3-clasificacion" className="w-full"><SelectValue /></SelectTrigger>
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
      </CardContent>
    </Card>
  );
}

/** Agrupa por día local sin alterar el orden que envía el servidor. */
function porDia(entradas: EntradaCronologia[]) {
  const dias = new Map<string, EntradaCronologia[]>();
  for (const e of entradas) {
    const clave = claveDia(new Date(e.event.occurred_at));
    dias.set(clave, [...(dias.get(clave) ?? []), e]);
  }
  return [...dias];
}

function Historial({ className, client, proyecto, activo, expirada }: { className?: string; client: GobiernoClient; proyecto: string; activo: string; expirada(): void }) {
  const [pagina, setPagina] = useState(1);
  const { carga, recargar } = useCarga(`historial:${proyecto}:${activo}:${pagina}`, s => client.historial(proyecto, activo, pagina, s), expirada);
  return (
    <Card className={className}>
      <CardHeader><CardTitle role="heading" aria-level={2}>Historial del activo</CardTitle><CardDescription>Eventos de todos los módulos sobre este activo, del más reciente al más antiguo.</CardDescription></CardHeader>
      <CardContent>
        {carga.estado === 'cargando' ? <Cargando etiqueta="Cargando el historial" />
          : carga.estado === 'error' ? <Fallo error={carga.error} reintentar={recargar} />
          : carga.datos.items.length === 0 ? <p className="text-sm text-muted-foreground">Todavía no hay eventos para este activo.</p>
          : <>
              <div className="flex flex-col gap-6">{porDia(carga.datos.items).map(([clave, entradas]) => (
                <section key={clave}>
                  <h3 className="mb-3 text-xs font-semibold text-muted-foreground first-letter:uppercase">{diaLargo(clave)}</h3>
                  <ol className="flex flex-col text-sm">{entradas.map(e => (
                    <li key={e.event.id} className="group/evento relative flex items-center gap-3.5 pb-5 last:pb-0">
                      <span className="absolute top-1/2 left-1 h-full w-0.5 -translate-y-2.5 bg-muted group-last/evento:hidden" aria-hidden="true" />
                      <span className={`relative size-2.5 shrink-0 rounded-full ring-4 ring-card ${e.event.outcome === 'SUCCESS' ? 'bg-primary' : COLOR_PUNTO[RESULTADO[e.event.outcome].tono]}`} aria-hidden="true" />
                      <span className="flex min-w-0 flex-1 flex-wrap items-center gap-x-3 gap-y-1"><span className="font-medium">{ACCIONES[e.event.action] ?? e.event.action}</span>
                        {e.event.outcome !== 'SUCCESS' ? <Insignia tono={RESULTADO[e.event.outcome].tono}>{RESULTADO[e.event.outcome].texto}</Insignia> : null}
                        {e.created_version ? <Insignia tono="info">Nueva versión</Insignia> : null}
                      </span>
                      <time className="shrink-0 text-xs text-muted-foreground tabular-nums" dateTime={e.event.occurred_at}>{formatoHora(e.event.occurred_at)}</time>
                    </li>))}
                  </ol>
                </section>))}
              </div>
              <Paginacion pagina={pagina} hayMas={carga.datos.hasNext} cambiar={setPagina} />
            </>}
      </CardContent>
    </Card>
  );
}
