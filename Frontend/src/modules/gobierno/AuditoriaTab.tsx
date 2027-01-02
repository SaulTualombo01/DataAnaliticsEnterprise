import { useState } from 'react';
import type { FormEvent } from 'react';

import { Button } from '@/components/ui/button';
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Field, FieldError, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { cn } from '@/lib/utils';
import { Actividad } from './Actividad';
import { Aparecer, Cargando, Fallo, Insignia, Paginacion, Vacio } from './comunes';
import { ACCIONES, RESULTADO, corto, diaLargo, fechaDeClave, formatoFecha } from './etiquetas';
import { useCarga } from './useCarga';
import type { Evento, FiltroAuditoria, GobiernoClient, ResultadoEvento } from './tipos';
import { RESULTADOS } from './tipos';

type Props = { client: GobiernoClient; proyecto: string; expirada(): void };

const TODOS = 'TODOS';
const OPCIONES_RESULTADO = [{ value: TODOS, label: 'Todos los resultados' }, ...RESULTADOS.map(r => ({ value: r, label: RESULTADO[r].texto }))];
const ACCION = /^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$/;
/** Convierte la fecha del control (día local) al instante UTC que espera el contrato. */
const inicioDelDia = (valor: string) => (valor ? fechaDeClave(valor).toISOString() : undefined);
const finDelDia = (valor: string) => {
  if (!valor) return undefined;
  const d = fechaDeClave(valor); d.setDate(d.getDate() + 1); return d.toISOString();
};

export function AuditoriaTab({ client, proyecto, expirada }: Props) {
  const [filtro, setFiltro] = useState<FiltroAuditoria>({});
  const [pagina, setPagina] = useState(1);
  const [accion, setAccion] = useState('');
  const [desde, setDesde] = useState('');
  const [hasta, setHasta] = useState('');
  const [dia, setDia] = useState<string | null>(null);
  const [errores, setErrores] = useState<{ accion?: string; fechas?: string }>({});
  const clave = `auditoria:${proyecto}:${pagina}:${filtro.action ?? ''}:${filtro.outcome ?? ''}:${filtro.from ?? ''}:${filtro.to ?? ''}`;
  const { carga, recargar } = useCarga(clave, s => client.auditoria(proyecto, filtro, pagina, s), expirada);

  function aplicar(evento: FormEvent<HTMLFormElement>) {
    evento.preventDefault();
    const nuevos: typeof errores = {};
    if (accion.trim() && !ACCION.test(accion.trim())) nuevos.accion = 'Usa un código de acción como m3.policies.create';
    if (desde && hasta && desde > hasta) nuevos.fechas = 'La fecha inicial no puede ser posterior a la final';
    setErrores(nuevos);
    if (Object.keys(nuevos).length) return;
    setFiltro(f => ({ ...f, action: accion.trim() || undefined, from: inicioDelDia(desde), to: finDelDia(hasta) }));
    setDia(desde && desde === hasta ? desde : null);
    setPagina(1);
  }

  function elegirDia(clave: string | null) {
    const valor = clave ?? '';
    setDia(clave); setDesde(valor); setHasta(valor); setErrores(x => ({ ...x, fechas: undefined }));
    setFiltro(f => ({ ...f, from: inicioDelDia(valor), to: finDelDia(valor) }));
    setPagina(1);
  }

  return (
    <div className="flex flex-col gap-5">
      <Actividad client={client} proyecto={proyecto} expirada={expirada} dia={dia} elegirDia={elegirDia} />
      <Card>
        <CardHeader>
          <CardTitle role="heading" aria-level={2}>{dia ? `Eventos del ${diaLargo(dia)}` : 'Eventos del proyecto'}</CardTitle>
          <CardDescription>Registro común de catálogo, calidad, gobierno, analítica y administración.</CardDescription>
          {dia ? <CardAction><Button size="sm" variant="outline" onClick={() => elegirDia(null)}>Quitar día</Button></CardAction> : null}
        </CardHeader>
        <CardContent className="flex flex-col gap-5">
          <form className="flex flex-wrap items-end gap-3" role="search" onSubmit={aplicar} noValidate>
            <Field className="w-full sm:w-auto sm:min-w-56 sm:flex-1" data-invalid={errores.accion ? true : undefined}>
              <FieldLabel htmlFor="m3-accion">Acción</FieldLabel>
              <Input id="m3-accion" value={accion} onChange={e => { setAccion(e.target.value); setErrores(x => ({ ...x, accion: undefined })); }}
                placeholder="m3.policies.create" spellCheck={false} aria-invalid={errores.accion ? true : undefined} />
              {errores.accion ? <FieldError>{errores.accion}</FieldError> : null}
            </Field>
            <Field className="min-w-32 flex-1 sm:max-w-44">
              <FieldLabel htmlFor="m3-desde">Desde</FieldLabel>
              <Input id="m3-desde" type="date" value={desde} onChange={e => { setDesde(e.target.value); setErrores(x => ({ ...x, fechas: undefined })); }} />
            </Field>
            <Field className="min-w-32 flex-1 sm:max-w-44" data-invalid={errores.fechas ? true : undefined}>
              <FieldLabel htmlFor="m3-hasta">Hasta</FieldLabel>
              <Input id="m3-hasta" type="date" value={hasta} onChange={e => { setHasta(e.target.value); setErrores(x => ({ ...x, fechas: undefined })); }} aria-invalid={errores.fechas ? true : undefined} />
            </Field>
            <Select items={OPCIONES_RESULTADO} value={filtro.outcome ?? TODOS} onValueChange={v => { setFiltro(f => ({ ...f, outcome: v === TODOS ? undefined : v as ResultadoEvento })); setPagina(1); }}>
              <SelectTrigger aria-label="Filtrar por resultado" className="w-full sm:w-48"><SelectValue /></SelectTrigger>
              <SelectContent>{OPCIONES_RESULTADO.map(o => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
            </Select>
            <Button type="submit" variant="outline" className="w-full sm:w-auto">Filtrar</Button>
          </form>
          {errores.fechas ? <p className="text-sm text-danger" role="alert">{errores.fechas}</p> : null}
          {carga.estado === 'cargando' ? <Cargando filas={6} etiqueta="Cargando eventos" />
            : carga.estado === 'error' ? <Fallo error={carga.error} reintentar={recargar} />
            : carga.datos.items.length === 0 ? <Vacio titulo={dia ? 'Sin eventos ese día' : 'Sin eventos con estos filtros'}>Amplía el periodo o quita algún filtro.</Vacio>
            : <Aparecer>
                <TablaEventos eventos={carga.datos.items} />
                <Paginacion pagina={pagina} hayMas={carga.datos.hasNext} cambiar={setPagina} />
              </Aparecer>}
        </CardContent>
      </Card>
    </div>
  );
}

const CABECERA = 'py-2 pr-4 font-semibold';
const CELDA = 'sm:py-3.5 sm:pr-4';

/** En pantallas pequeñas cada evento pasa a ser una fila de lista; los roles conservan la tabla para el lector de pantalla. */
function TablaEventos({ eventos }: { eventos: Evento[] }) {
  return (
    <div className="sm:overflow-x-auto">
      <table role="table" className="w-full text-left text-sm max-sm:block sm:min-w-[620px]">
        <caption className="sr-only">Eventos de auditoría del proyecto</caption>
        <thead role="rowgroup" className="border-b text-xs text-muted-foreground max-sm:sr-only">
          <tr role="row">{['Fecha', 'Acción', 'Resultado', 'Recurso', 'Actor'].map(c => <th key={c} role="columnheader" scope="col" className={CABECERA}>{c}</th>)}</tr>
        </thead>
        <tbody role="rowgroup" className="divide-y max-sm:block">{eventos.map(e => (
          <tr key={e.id} role="row" className="transition-colors max-sm:grid max-sm:grid-cols-[minmax(0,1fr)_auto] max-sm:gap-x-3 max-sm:gap-y-1.5 max-sm:py-4 max-sm:first:pt-0 sm:hover:bg-background">
            <td role="cell" className={cn(CELDA, 'text-muted-foreground tabular-nums max-sm:order-3 max-sm:text-xs sm:whitespace-nowrap')}><time dateTime={e.occurred_at}>{formatoFecha(e.occurred_at)}</time></td>
            <td role="cell" className={CELDA}><span className="block font-medium">{ACCIONES[e.action] ?? e.action}</span><span className="block font-mono text-xs break-words text-muted-foreground">{e.action}</span></td>
            <td role="cell" className={cn(CELDA, 'max-sm:order-2')}><Insignia tono={RESULTADO[e.outcome].tono}>{RESULTADO[e.outcome].texto}</Insignia></td>
            <td role="cell" className={cn(CELDA, 'font-mono text-xs max-sm:order-5 max-sm:col-span-2')}>{e.resource_type}<span className="text-muted-foreground max-sm:ml-2 sm:block">{corto(e.resource_id)}</span></td>
            <td role="cell" className={cn(CELDA, 'font-mono text-xs max-sm:order-4 max-sm:text-right')}>{e.actor_type === 'ANONYMOUS' ? 'Anónimo' : corto(e.actor_id)}</td>
          </tr>))}
        </tbody>
      </table>
    </div>
  );
}
