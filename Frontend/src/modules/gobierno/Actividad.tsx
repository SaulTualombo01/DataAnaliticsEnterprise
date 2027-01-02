import { useEffect, useMemo, useRef, useState } from 'react';
import type { CSSProperties, KeyboardEvent } from 'react';
import { createPortal } from 'react-dom';

import { Card, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Skeleton } from '@/components/ui/skeleton';
import { cn } from '@/lib/utils';
import { Numero } from '@/shared/movimiento';
import { Fallo } from './comunes';
import { claveDia, diaLargo, fechaDeClave, plural } from './etiquetas';
import { useCarga } from './useCarga';
import type { Evento, GobiernoClient, ResultadoEvento } from './tipos';
import { TAMANO_MAXIMO } from './tipos';

const SEMANAS = 26;
/** Tope de páginas que se piden para reunir el periodo; si no alcanza, los días anteriores se marcan sin cargar. */
const PAGINAS_MAXIMAS = 10;
const NIVELES = ['bg-muted', 'bg-primary/25', 'bg-primary/50', 'bg-primary/75', 'bg-primary'];
const SIN_CARGAR = 'bg-[repeating-linear-gradient(135deg,var(--muted)_0_3px,transparent_3px_6px)]';
const PUNTOS: { resultado: ResultadoEvento; texto: string; color: string }[] = [
  { resultado: 'SUCCESS', texto: 'Correctos', color: 'bg-success' },
  { resultado: 'DENIED', texto: 'Denegados', color: 'bg-chart-2' },
  { resultado: 'FAILURE', texto: 'Fallidos', color: 'bg-destructive' },
];
const mes = new Intl.DateTimeFormat('es-EC', { month: 'short' });

type Conteo = Record<ResultadoEvento, number> & { total: number };
type Periodo = { eventos: Evento[]; completo: boolean };
const VACIO: Conteo = { SUCCESS: 0, FAILURE: 0, DENIED: 0, total: 0 };

/** Semanas de lunes a domingo; la última contiene el día de hoy y no incluye días futuros. */
function calendario(hoy: Date): string[][] {
  const lunes = new Date(hoy.getFullYear(), hoy.getMonth(), hoy.getDate() - ((hoy.getDay() + 6) % 7) - (SEMANAS - 1) * 7);
  const limite = claveDia(hoy);
  return Array.from({ length: SEMANAS }, (_, s) => Array.from({ length: 7 }, (_, d) =>
    claveDia(new Date(lunes.getFullYear(), lunes.getMonth(), lunes.getDate() + s * 7 + d))).filter(c => c <= limite));
}

async function reunir(client: GobiernoClient, proyecto: string, desde: string, signal: AbortSignal): Promise<Periodo> {
  const eventos: Evento[] = [];
  for (let pagina = 1; pagina <= PAGINAS_MAXIMAS; pagina++) {
    const r = await client.auditoria(proyecto, { from: desde }, pagina, signal, TAMANO_MAXIMO);
    eventos.push(...r.items);
    if (!r.hasNext) return { eventos, completo: true };
  }
  return { eventos, completo: false };
}

export function Actividad({ client, proyecto, expirada, dia, elegirDia }: {
  client: GobiernoClient; proyecto: string; expirada(): void; dia: string | null; elegirDia(clave: string | null): void;
}) {
  const semanas = useMemo(() => calendario(new Date()), []);
  const desde = fechaDeClave(semanas[0][0]).toISOString();
  const { carga, recargar } = useCarga(`actividad:${proyecto}:${desde}`, s => reunir(client, proyecto, desde, s), expirada);
  return (
    <Card>
      <CardHeader>
        <CardTitle role="heading" aria-level={2}>Actividad del proyecto</CardTitle>
        <CardDescription>Cada cuadrito es un día de los últimos seis meses. Elige uno para ver sus eventos.</CardDescription>
      </CardHeader>
      <CardContent>
        {carga.estado === 'cargando'
          ? <div role="status" aria-busy="true" aria-label="Cargando la actividad"><Skeleton className="h-52 w-full rounded-xl" /></div>
          : carga.estado === 'error' ? <Fallo error={carga.error} reintentar={recargar} />
          : <Mapa semanas={semanas} periodo={carga.datos} dia={dia} elegirDia={elegirDia} />}
      </CardContent>
    </Card>
  );
}

function Mapa({ semanas, periodo, dia, elegirDia }: { semanas: string[][]; periodo: Periodo; dia: string | null; elegirDia(clave: string | null): void }) {
  const { porDia, total, maximo, masActivo, primero } = useMemo(() => {
    const porDia = new Map<string, Conteo>();
    const total = { ...VACIO };
    for (const e of periodo.eventos) {
      const clave = claveDia(new Date(e.occurred_at));
      const c = porDia.get(clave) ?? { ...VACIO };
      c[e.outcome] += 1; c.total += 1; total[e.outcome] += 1; total.total += 1;
      porDia.set(clave, c);
    }
    const masActivo = [...porDia].reduce<[string, Conteo] | null>((m, x) => (!m || x[1].total > m[1].total ? x : m), null);
    const primero = periodo.completo || !porDia.size ? '' : [...porDia.keys()].reduce((a, b) => (a < b ? a : b));
    return { porDia, total, maximo: Math.max(4, masActivo?.[1].total ?? 0), masActivo, primero };
  }, [periodo]);

  const hoy = semanas[semanas.length - 1][semanas[semanas.length - 1].length - 1];
  const [enfocado, setEnfocado] = useState(dia ?? hoy);
  const [globo, setGlobo] = useState<{ clave: string; x: number; y: number } | null>(null);
  const cuadros = useRef<HTMLDivElement>(null);
  const marco = useRef<HTMLDivElement>(null);
  useEffect(() => { if (marco.current) marco.current.scrollLeft = marco.current.scrollWidth; }, []);

  const detalle = (clave: string) => {
    if (clave < primero) return 'sin cargar';
    const c = porDia.get(clave) ?? VACIO;
    if (!c.total) return 'sin eventos';
    const avisos = [c.DENIED ? plural(c.DENIED, 'denegado') : '', c.FAILURE ? plural(c.FAILURE, 'fallido') : ''].filter(Boolean);
    return [plural(c.total, 'evento'), ...avisos].join(', ');
  };
  const mostrar = (clave: string, boton: HTMLElement) => {
    const r = boton.getBoundingClientRect();
    setGlobo({ clave, x: Math.min(Math.max(r.left + r.width / 2, 110), window.innerWidth - 110), y: r.top });
  };
  function mover(e: KeyboardEvent<HTMLDivElement>) {
    const pasos: Record<string, number> = { ArrowUp: -1, ArrowDown: 1, ArrowLeft: -7, ArrowRight: 7 };
    if (!(e.key in pasos)) return;
    e.preventDefault();
    const todos = semanas.flat();
    const destino = todos[todos.indexOf(enfocado) + pasos[e.key]];
    if (!destino) return;
    setEnfocado(destino);
    cuadros.current?.querySelector<HTMLElement>(`[data-dia="${destino}"]`)?.focus();
  }

  const meses = semanas.map((s, i) => {
    const propio = s[0].slice(0, 7);
    const nuevo = i === 0 || semanas[i - 1][0].slice(0, 7) !== propio;
    const cabe = i > 0 || semanas[2][0].slice(0, 7) === propio;
    return nuevo && cabe && i < SEMANAS - 1 ? mes.format(fechaDeClave(s[0])) : '';
  });

  return (
    <div className="flex flex-col gap-x-10 gap-y-6 lg:flex-row lg:items-center">
      <div className="max-w-full min-w-0 self-start">
        <div ref={marco} className="-mx-1.5 overflow-x-auto px-1.5 pb-1.5" onScroll={() => setGlobo(null)}>
          <div className="grid w-max grid-cols-[1.75rem_auto] gap-x-2 gap-y-1.5 text-xs text-muted-foreground">
            <span />
            <div className="grid grid-cols-[repeat(26,0.875rem)] gap-[3px]" aria-hidden="true">
              {meses.map((m, i) => <span key={semanas[i][0]} className="w-0 whitespace-nowrap">{m}</span>)}
            </div>
            <div className="grid grid-rows-7 gap-[3px]" aria-hidden="true">
              {['Lun', '', 'Mié', '', 'Vie', '', ''].map((d, i) => <span key={i} className="flex h-0 min-h-full items-center">{d}</span>)}
            </div>
            <div ref={cuadros} role="group" aria-label="Actividad por día; usa las flechas para recorrerla" onKeyDown={mover} onMouseLeave={() => setGlobo(null)}
              className="grid grid-flow-col grid-cols-[repeat(26,0.875rem)] grid-rows-7 gap-[3px]">
              {semanas.flatMap((dias, semana) => dias.map(clave => {
                const cantidad = porDia.get(clave)?.total ?? 0;
                const cargado = clave >= primero;
                return (
                  <button key={clave} type="button" data-dia={clave} tabIndex={clave === enfocado ? 0 : -1} disabled={!cargado}
                    aria-label={`${diaLargo(clave)}: ${detalle(clave)}`} aria-pressed={clave === dia} style={{ '--i': semana } as CSSProperties}
                    onClick={() => { setEnfocado(clave); elegirDia(clave === dia ? null : clave); }}
                    onMouseEnter={e => mostrar(clave, e.currentTarget)} onFocus={e => mostrar(clave, e.currentTarget)} onBlur={() => setGlobo(null)}
                    className={cn('pop aspect-square w-full cursor-pointer rounded-[28%] transition-[box-shadow,scale] duration-150 hover:scale-110 focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-ring disabled:cursor-default motion-reduce:transition-none',
                      cargado ? NIVELES[cantidad ? Math.ceil((cantidad / maximo) * 4) : 0] : SIN_CARGAR,
                      clave === dia && 'shadow-[0_0_0_2px_var(--card),0_0_0_4px_var(--brand)]')} />
                );
              }))}
            </div>
          </div>
        </div>
        <div className="mt-3 flex flex-wrap items-center justify-between gap-x-4 gap-y-2 text-xs text-muted-foreground">
          <p>{periodo.completo ? `Hasta hoy, ${diaLargo(hoy)}` : `Se cargaron los ${total.total} eventos más recientes; los días rayados quedan fuera.`}</p>
          <p className="flex items-center gap-1.5">Menos{NIVELES.map(n => <span key={n} className={cn('size-3 rounded-[28%]', n)} aria-hidden="true" />)}Más</p>
        </div>
      </div>

      <div className="ink-card flex min-w-0 flex-1 flex-col gap-5 rounded-2xl bg-card p-5 sm:p-6">
        <div className="flex items-center gap-4">
          <span className="text-4xl leading-none font-semibold tracking-[-0.03em] text-brand tabular-nums"><Numero valor={total.total} /></span>
          <p className="text-sm leading-snug text-muted-foreground">{total.total === 1 ? 'evento' : 'eventos'} en {plural(porDia.size, 'día')} con actividad
            {masActivo ? <span className="block">El más activo: <span className="font-semibold text-foreground">{diaLargo(masActivo[0])}</span></span> : null}</p>
        </div>
        <ul className="grid grid-cols-3 gap-2 sm:gap-3">{PUNTOS.map(p => (
          <li key={p.resultado} className="flex min-w-0 flex-col gap-1 rounded-xl bg-raised px-2 py-3 sm:px-4 sm:py-3.5">
            <span className="text-xl leading-tight font-semibold text-brand tabular-nums"><Numero valor={total[p.resultado]} /></span>
            <span className="flex items-center gap-1 text-xs text-muted-foreground sm:gap-1.5 sm:text-sm"><span className={cn('size-2 shrink-0 rounded-full', p.color)} aria-hidden="true" />{p.texto}</span>
          </li>))}
        </ul>
      </div>
      {globo ? createPortal(
        <div aria-hidden="true" style={{ left: globo.x, top: globo.y - 8 }}
          className="pointer-events-none fixed z-50 w-max max-w-56 -translate-x-1/2 -translate-y-full rounded-md bg-brand px-3 py-2 text-center text-xs leading-snug text-brand-foreground shadow-float">
          <span className="block font-semibold">{diaLargo(globo.clave)}</span>{detalle(globo.clave)}
        </div>, document.body) : null}
    </div>
  );
}
