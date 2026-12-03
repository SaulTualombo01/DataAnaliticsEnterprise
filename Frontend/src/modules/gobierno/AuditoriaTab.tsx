import { useMemo, useState } from 'react';
import type { FormEvent } from 'react';
import { Bar, BarChart, CartesianGrid, Legend, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';

import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Field, FieldError, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Aparecer, Cargando, Fallo, Insignia, Paginacion, Vacio } from './comunes';
import { ACCIONES, RESULTADO, corto, formatoFecha } from './etiquetas';
import { useCarga } from './useCarga';
import type { Evento, FiltroAuditoria, GobiernoClient, ResultadoEvento } from './tipos';
import { RESULTADOS } from './tipos';

type Props = { client: GobiernoClient; proyecto: string; expirada(): void };

const TODOS = 'TODOS';
const OPCIONES_RESULTADO = [{ value: TODOS, label: 'Todos los resultados' }, ...RESULTADOS.map(r => ({ value: r, label: RESULTADO[r].texto }))];
const ACCION = /^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$/;
const dia = new Intl.DateTimeFormat('es-EC', { day: '2-digit', month: 'short' });
// Colores semánticos legibles en modo claro y oscuro.
const COLORES: Record<ResultadoEvento, string> = { SUCCESS: '#1D9E75', FAILURE: '#E24B4A', DENIED: '#BA7517' };

/** Convierte la fecha del control (día local) al instante UTC que espera el contrato. */
const inicioDelDia = (valor: string) => (valor ? new Date(`${valor}T00:00:00`).toISOString() : undefined);
const finDelDia = (valor: string) => {
  if (!valor) return undefined;
  const d = new Date(`${valor}T00:00:00`); d.setDate(d.getDate() + 1); return d.toISOString();
};

export function AuditoriaTab({ client, proyecto, expirada }: Props) {
  const [filtro, setFiltro] = useState<FiltroAuditoria>({});
  const [pagina, setPagina] = useState(1);
  const [accion, setAccion] = useState('');
  const [desde, setDesde] = useState('');
  const [hasta, setHasta] = useState('');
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
    setPagina(1);
  }

  return (
    <div className="flex flex-col gap-4">
      <Card size="sm">
        <CardHeader><CardTitle>Eventos del proyecto</CardTitle><CardDescription>Registro común de la plataforma: catálogo, calidad, gobierno, analítica y administración del proyecto.</CardDescription></CardHeader>
        <CardContent className="flex flex-col gap-3">
          <form className="flex flex-wrap items-end gap-2" role="search" onSubmit={aplicar} noValidate>
            <Field className="min-w-48 flex-1" data-invalid={errores.accion ? true : undefined}>
              <FieldLabel htmlFor="m3-accion">Acción</FieldLabel>
              <Input id="m3-accion" value={accion} onChange={e => { setAccion(e.target.value); setErrores(x => ({ ...x, accion: undefined })); }}
                placeholder="m3.policies.create" spellCheck={false} aria-invalid={errores.accion ? true : undefined} />
              {errores.accion ? <FieldError>{errores.accion}</FieldError> : null}
            </Field>
            <Field className="w-40">
              <FieldLabel htmlFor="m3-desde">Desde</FieldLabel>
              <Input id="m3-desde" type="date" value={desde} onChange={e => { setDesde(e.target.value); setErrores(x => ({ ...x, fechas: undefined })); }} />
            </Field>
            <Field className="w-40" data-invalid={errores.fechas ? true : undefined}>
              <FieldLabel htmlFor="m3-hasta">Hasta</FieldLabel>
              <Input id="m3-hasta" type="date" value={hasta} onChange={e => { setHasta(e.target.value); setErrores(x => ({ ...x, fechas: undefined })); }} aria-invalid={errores.fechas ? true : undefined} />
            </Field>
            <Select items={OPCIONES_RESULTADO} value={filtro.outcome ?? TODOS} onValueChange={v => { setFiltro(f => ({ ...f, outcome: v === TODOS ? undefined : v as ResultadoEvento })); setPagina(1); }}>
              <SelectTrigger aria-label="Filtrar por resultado" className="w-48"><SelectValue /></SelectTrigger>
              <SelectContent>{OPCIONES_RESULTADO.map(o => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
            </Select>
            <Button type="submit" variant="outline">Filtrar</Button>
          </form>
          {errores.fechas ? <p className="text-sm text-destructive" role="alert">{errores.fechas}</p> : null}
          {carga.estado === 'cargando' ? <Cargando filas={6} etiqueta="Cargando eventos" />
            : carga.estado === 'error' ? <Fallo error={carga.error} reintentar={recargar} />
            : carga.datos.items.length === 0 ? <Vacio titulo="Sin eventos con estos filtros">Amplía el periodo o quita algún filtro.</Vacio>
            : <Aparecer className="flex flex-col gap-4">
                <GraficoPorDia eventos={carga.datos.items} />
                <TablaEventos eventos={carga.datos.items} />
                <Paginacion pagina={pagina} hayMas={carga.datos.hasNext} cambiar={setPagina} />
              </Aparecer>}
        </CardContent>
      </Card>
    </div>
  );
}

function GraficoPorDia({ eventos }: { eventos: Evento[] }) {
  const datos = useMemo(() => {
    const porDia = new Map<string, { clave: string; dia: string; SUCCESS: number; FAILURE: number; DENIED: number }>();
    for (const e of eventos) {
      const fecha = new Date(e.occurred_at);
      const clave = `${fecha.getFullYear()}-${String(fecha.getMonth() + 1).padStart(2, '0')}-${String(fecha.getDate()).padStart(2, '0')}`;
      const fila = porDia.get(clave) ?? { clave, dia: dia.format(fecha), SUCCESS: 0, FAILURE: 0, DENIED: 0 };
      fila[e.outcome] += 1; porDia.set(clave, fila);
    }
    return [...porDia.values()].sort((a, b) => a.clave.localeCompare(b.clave));
  }, [eventos]);
  return (
    <figure className="flex flex-col gap-1">
      <figcaption className="text-xs text-muted-foreground">Eventos por día en esta página, según su resultado</figcaption>
      <div className="h-48 w-full">
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={datos} margin={{ top: 8, right: 8, bottom: 0, left: -16 }}>
            <CartesianGrid strokeDasharray="3 3" stroke="var(--border)" vertical={false} />
            <XAxis dataKey="dia" stroke="var(--muted-foreground)" fontSize={12} />
            <YAxis allowDecimals={false} stroke="var(--muted-foreground)" fontSize={12} />
            <Tooltip formatter={(valor, nombre) => [valor, RESULTADO[nombre as ResultadoEvento].texto]} />
            <Legend formatter={nombre => RESULTADO[nombre as ResultadoEvento].texto} />
            {RESULTADOS.map(r => <Bar key={r} dataKey={r} stackId="eventos" fill={COLORES[r]} />)}
          </BarChart>
        </ResponsiveContainer>
      </div>
    </figure>
  );
}

function TablaEventos({ eventos }: { eventos: Evento[] }) {
  return (
    <div className="overflow-x-auto">
      <table className="w-full min-w-[640px] text-left text-sm">
        <caption className="sr-only">Eventos de auditoría del proyecto</caption>
        <thead className="text-xs text-muted-foreground">
          <tr><th scope="col" className="py-2 font-medium">Fecha</th><th scope="col" className="py-2 font-medium">Acción</th>
            <th scope="col" className="py-2 font-medium">Recurso</th><th scope="col" className="py-2 font-medium">Actor</th>
            <th scope="col" className="py-2 font-medium">Resultado</th></tr>
        </thead>
        <tbody className="divide-y">{eventos.map(e => (
          <tr key={e.id}>
            <td className="py-2 whitespace-nowrap text-muted-foreground"><time dateTime={e.occurred_at}>{formatoFecha(e.occurred_at)}</time></td>
            <td className="py-2">{ACCIONES[e.action] ?? e.action}<span className="block font-mono text-xs text-muted-foreground">{e.action}</span></td>
            <td className="py-2 font-mono text-xs">{e.resource_type}<span className="block text-muted-foreground">{corto(e.resource_id)}</span></td>
            <td className="py-2 font-mono text-xs">{e.actor_type === 'ANONYMOUS' ? 'Anónimo' : corto(e.actor_id)}</td>
            <td className="py-2"><Insignia tono={RESULTADO[e.outcome].tono}>{RESULTADO[e.outcome].texto}</Insignia></td>
          </tr>))}
        </tbody>
      </table>
    </div>
  );
}
