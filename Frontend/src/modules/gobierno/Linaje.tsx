import { useId, useLayoutEffect, useRef, useState } from 'react';
import { zodResolver } from '@hookform/resolvers/zod';
import { motion, useReducedMotion } from 'motion/react';
import { useForm, useWatch } from 'react-hook-form';
import type { z } from 'zod';
import { ArrowRight, Plus } from 'lucide-react';

import { Button } from '@/components/ui/button';
import { Field, FieldLabel } from '@/components/ui/field';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { toast } from '@/components/ui/toast';
import { ApiError, message } from '@/shared/errors';
import { Aparecer, Cargando, Fallo, Insignia } from './comunes';
import { esquemaRelacion } from './esquemas';
import { DIRECCION, RELACION, corto } from './etiquetas';
import { CampoLista, CampoTexto, ConMotivo, Formulario } from './formularios';
import { useCarga } from './useCarga';
import type { Direccion, GobiernoClient, Grafo, Relacion } from './tipos';
import { DIRECCIONES, TIPOS_RELACION } from './tipos';

type Props = {
  client: GobiernoClient; proyecto: string; activo: string;
  /** Linaje directo que ya trae el resumen del activo (ambos sentidos, un nivel). */
  inicial: Grafo | null;
  puede: boolean; expirada(): void; cambiado(): void;
};

const OPCIONES_DIRECCION = DIRECCIONES.map(d => ({ value: d, label: DIRECCION[d] }));
const OPCIONES_NIVEL = [1, 2, 3, 4, 5].map(n => ({ value: String(n), label: n === 1 ? '1 nivel' : `${n} niveles` }));
const OPCIONES_TIPO = TIPOS_RELACION.map(t => ({ value: t, label: RELACION[t].texto }));
const OPCIONES_SENTIDO = [{ value: 'DESTINO', label: 'El otro activo es destino' }, { value: 'ORIGEN', label: 'El otro activo es origen' }];

/** Linaje del activo: gráfico por niveles, lista de relaciones vigentes, registro y retiro. */
export function Linaje({ client, proyecto, activo, inicial, puede, expirada, cambiado }: Props) {
  const [direccion, setDireccion] = useState<Direccion>('AMBOS');
  const [profundidad, setProfundidad] = useState(1);
  const [vuelta, setVuelta] = useState(0);
  const [registrando, setRegistrando] = useState(false);
  const idDireccion = useId();
  const idNivel = useId();
  const actualizado = () => { setVuelta(v => v + 1); cambiado(); };
  const contenido = { activo, puede, retirar: async (r: Relacion, reason: string) => {
    try {
      await client.retirarRelacion(proyecto, r.id, reason);
      toast.add({ type: 'success', title: 'Relación retirada', description: 'Se conserva en el historial y en sus versiones.' });
      actualizado();
      return true;
    } catch (e) {
      toast.add({ type: 'error', title: 'No se pudo retirar la relación', description: message(e) });
      return false;
    }
  } };

  return (
    <div className="flex flex-col gap-3">
      <div className="flex flex-wrap items-end gap-2">
        <Field className="w-auto">
          <FieldLabel htmlFor={idDireccion}>Mostrar</FieldLabel>
          <Select items={OPCIONES_DIRECCION} value={direccion} onValueChange={v => setDireccion(v as Direccion)}>
            <SelectTrigger id={idDireccion} size="sm" className="w-44"><SelectValue /></SelectTrigger>
            <SelectContent>{OPCIONES_DIRECCION.map(o => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
          </Select>
        </Field>
        <Field className="w-auto">
          <FieldLabel htmlFor={idNivel}>Profundidad</FieldLabel>
          <Select items={OPCIONES_NIVEL} value={String(profundidad)} onValueChange={v => setProfundidad(Number(v))}>
            <SelectTrigger id={idNivel} size="sm" className="w-28"><SelectValue /></SelectTrigger>
            <SelectContent>{OPCIONES_NIVEL.map(o => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
          </Select>
        </Field>
        {puede && !registrando
          ? <Button size="sm" variant="outline" className="ml-auto" onClick={() => setRegistrando(true)}><Plus aria-hidden="true" />Registrar relación</Button>
          : null}
      </div>
      {registrando
        ? <FormRelacion client={client} proyecto={proyecto} activo={activo} cerrar={() => setRegistrando(false)} registrada={actualizado} />
        : null}
      {direccion === 'AMBOS' && profundidad === 1 && vuelta === 0 && inicial
        ? <Contenido grafo={inicial} {...contenido} />
        : <GrafoCargado key={`${direccion}:${profundidad}:${vuelta}`} client={client} proyecto={proyecto} direccion={direccion}
            profundidad={profundidad} expirada={expirada} {...contenido} />}
    </div>
  );
}

type PropsContenido = { activo: string; puede: boolean; retirar(r: Relacion, reason: string): Promise<boolean> };

function GrafoCargado({ client, proyecto, direccion, profundidad, expirada, ...resto }: PropsContenido & {
  client: GobiernoClient; proyecto: string; direccion: Direccion; profundidad: number; expirada(): void;
}) {
  const { carga, recargar } = useCarga(`linaje:${proyecto}:${resto.activo}:${direccion}:${profundidad}`,
    s => client.linaje(proyecto, resto.activo, direccion, profundidad, s), expirada);
  if (carga.estado === 'cargando') return <Cargando filas={3} etiqueta="Cargando el linaje" />;
  if (carga.estado === 'error') return <Fallo error={carga.error} reintentar={recargar} />;
  return <Contenido grafo={carga.datos} {...resto} />;
}

function Contenido({ grafo, activo, puede, retirar }: PropsContenido & { grafo: Grafo }) {
  const [retirando, setRetirando] = useState<string | null>(null);
  if (grafo.relations.length === 0) return <p className="text-sm text-muted-foreground">No hay relaciones de linaje vigentes para este activo.</p>;
  const nombre = (id: string) => id === activo ? 'Este activo' : corto(id);
  return (
    <Aparecer className="flex flex-col gap-3">
      {grafo.truncated
        ? <p role="status" className="rounded-md bg-amber-500/15 px-3 py-2 text-sm text-amber-800 dark:text-amber-300">El linaje es muy grande: se muestra solo una parte. Reduce la profundidad para verlo completo.</p>
        : null}
      <Diagrama grafo={grafo} activo={activo} />
      <ul className="divide-y text-sm" aria-label="Relaciones de linaje vigentes">
        {grafo.relations.map(r => (
          <li key={r.id} className="flex flex-col gap-2 py-2">
            <div className="flex flex-wrap items-center gap-2">
              <span className="font-mono text-xs" title={r.origin_asset_id}>{nombre(r.origin_asset_id)}</span>
              <ArrowRight className="size-3.5 text-muted-foreground" aria-label="hacia" />
              <span className="font-mono text-xs" title={r.target_asset_id}>{nombre(r.target_asset_id)}</span>
              <Insignia tono="info">{RELACION[r.type].texto}</Insignia>
              {puede && retirando !== r.id
                ? <Button size="xs" variant="ghost" className="ml-auto"
                    aria-label={`Retirar la relación ${nombre(r.origin_asset_id)} hacia ${nombre(r.target_asset_id)}`}
                    onClick={() => setRetirando(r.id)}>Retirar</Button>
                : null}
            </div>
            {r.description ? <p className="text-muted-foreground">{r.description}</p> : null}
            {retirando === r.id
              ? <ConMotivo etiqueta="Motivo del retiro" accion="Retirar relación" ejecutar={m => retirar(r, m)} cerrar={() => setRetirando(null)} />
              : null}
          </li>))}
      </ul>
    </Aparecer>
  );
}

const ANCHO = 140;
const ALTO = 44;
const PASO_X = 200;
const PASO_Y = 60;

/** Columnas por distancia: orígenes a la izquierda, el activo al centro y destinos a la derecha. */
function Diagrama({ grafo, activo }: { grafo: Grafo; activo: string }) {
  const reducir = useReducedMotion();
  const idFlecha = useId();
  const marco = useRef<HTMLDivElement>(null);
  const columnas = new Map<number, string[]>();
  for (const n of [...grafo.nodes].sort((a, b) => a.distance - b.distance || a.asset_id.localeCompare(b.asset_id))) {
    columnas.set(n.distance, [...(columnas.get(n.distance) ?? []), n.asset_id]);
  }
  const distancias = [...columnas.keys()];
  const minima = Math.min(...distancias);
  const filas = Math.max(...[...columnas.values()].map(c => c.length));
  const posicion = new Map<string, { x: number; y: number; distancia: number }>();
  for (const [d, ids] of columnas) {
    const margen = (filas - ids.length) * PASO_Y / 2;
    ids.forEach((id, i) => posicion.set(id, { x: (d - minima) * PASO_X, y: margen + i * PASO_Y, distancia: d }));
  }
  const ancho = (distancias.length - 1) * PASO_X + ANCHO;
  const alto = (filas - 1) * PASO_Y + ALTO;
  const nivel = (d: number) => d === 0 ? 'Activo abierto' : `${d < 0 ? 'Origen' : 'Destino'} · nivel ${Math.abs(d)}`;
  const centro = (posicion.get(activo)?.x ?? 0) + ANCHO / 2;
  useLayoutEffect(() => {
    const m = marco.current;
    if (!m) return;
    const centrar = () => {
      if (m.scrollWidth > m.clientWidth) m.scrollLeft = centro + parseFloat(getComputedStyle(m).paddingLeft) - m.clientWidth / 2;
    };
    centrar();
    if (typeof ResizeObserver === 'undefined') return;
    const observador = new ResizeObserver(centrar);
    observador.observe(m);
    return () => observador.disconnect();
  }, [centro]);
  const animar = (retardo: number) => reducir ? {} : { initial: { opacity: 0 }, animate: { opacity: 1 }, transition: { duration: 0.25, delay: retardo } };

  return (
    <div ref={marco} className="overflow-x-auto rounded-md border bg-muted/30 p-3">
      <svg role="img" aria-label="Gráfico de linaje del activo" width={ancho} height={alto} viewBox={`0 0 ${ancho} ${alto}`} className="mx-auto block">
        <defs>
          <marker id={idFlecha} viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
            <path d="M0 0 L10 5 L0 10 z" className="fill-muted-foreground" />
          </marker>
        </defs>
        {grafo.relations.map(r => {
          const a = posicion.get(r.origin_asset_id);
          const b = posicion.get(r.target_asset_id);
          if (!a || !b) return null;
          const [x1, y1, x2, y2] = [a.x + ANCHO, a.y + ALTO / 2, b.x, b.y + ALTO / 2];
          const medio = (x1 + x2) / 2;
          return (
            <motion.g key={r.id} {...animar(0.1)}>
              <path d={`M${x1} ${y1} C${medio} ${y1} ${medio} ${y2} ${x2 - 2} ${y2}`} fill="none" strokeWidth={1.5}
                className="stroke-muted-foreground" markerEnd={`url(#${idFlecha})`} />
              <text x={medio} y={(y1 + y2) / 2 - 6} textAnchor="middle" fontSize={11} strokeWidth={4} paintOrder="stroke"
                className="fill-muted-foreground stroke-background">{RELACION[r.type].texto}</text>
            </motion.g>);
        })}
        {[...posicion].map(([id, p]) => {
          const principal = id === activo;
          return (
            <motion.g key={id} {...animar(Math.abs(p.distancia) * 0.08)}>
              <title>{id}</title>
              <rect x={p.x} y={p.y} width={ANCHO} height={ALTO} rx={8} strokeWidth={principal ? 0 : 1}
                className={principal ? 'fill-primary' : 'fill-card stroke-border'} />
              <text x={p.x + ANCHO / 2} y={p.y + 18} textAnchor="middle" fontSize={12} fontWeight={500}
                className={principal ? 'fill-primary-foreground' : 'fill-foreground font-mono'}>{principal ? 'Este activo' : corto(id)}</text>
              <text x={p.x + ANCHO / 2} y={p.y + 34} textAnchor="middle" fontSize={10}
                className={principal ? 'fill-primary-foreground/80' : 'fill-muted-foreground'}>{nivel(p.distancia)}</text>
            </motion.g>);
        })}
      </svg>
    </div>
  );
}

function FormRelacion({ client, proyecto, activo, cerrar, registrada }: {
  client: GobiernoClient; proyecto: string; activo: string; cerrar(): void; registrada(): void;
}) {
  const esquema = esquemaRelacion(activo);
  const form = useForm<z.input<typeof esquema>>({
    resolver: zodResolver(esquema), mode: 'onChange',
    defaultValues: { sentido: 'DESTINO', otro: '', type: undefined, description: '', reason: '' },
  });
  const tipo = useWatch({ control: form.control, name: 'type' });
  const [error, setError] = useState('');
  async function enviar(datos: z.input<typeof esquema>) {
    const v = esquema.parse(datos);
    const [origen, destino] = v.sentido === 'DESTINO' ? [activo, v.otro] : [v.otro, activo];
    setError('');
    try {
      const directo = await client.linaje(proyecto, activo, v.sentido === 'DESTINO' ? 'DESTINOS' : 'ORIGENES', 1);
      if (directo.relations.some(r => r.origin_asset_id === origen && r.target_asset_id === destino && r.type === v.type)) {
        setError('Esa relación ya está registrada y vigente.');
        return;
      }
      await client.registrarRelacion(proyecto, { origin_asset_id: origen, target_asset_id: destino, type: v.type, description: v.description || null, reason: v.reason });
      toast.add({ type: 'success', title: 'Relación registrada', description: `${RELACION[v.type].texto}: ${corto(origen)} → ${corto(destino)}` });
      registrada();
      cerrar();
    } catch (e) {
      const status = e instanceof ApiError ? e.status : 0;
      setError(status === 404 ? 'El otro activo no está en el catálogo de este proyecto.'
        : status === 409 ? 'Esa relación crearía un ciclo: el linaje no puede volver al mismo activo.'
        : message(e));
    }
  }
  return (
    <Formulario enviar={form.handleSubmit(enviar)} enviando={form.formState.isSubmitting} accion="Guardar relación" cerrar={cerrar} error={error}>
      <CampoLista control={form.control} name="sentido" etiqueta="Sentido" opciones={OPCIONES_SENTIDO} />
      <CampoTexto control={form.control} name="otro" etiqueta="Otro activo (UUID)" ayuda="Debe estar registrado en el catálogo de M1 del proyecto." />
      <CampoLista control={form.control} name="type" etiqueta="Tipo de relación" opciones={OPCIONES_TIPO} ayuda={tipo ? RELACION[tipo].ayuda : undefined} />
      <CampoTexto control={form.control} name="description" etiqueta="Descripción (opcional)" />
      <CampoTexto control={form.control} name="reason" etiqueta="Motivo del cambio" />
    </Formulario>
  );
}
