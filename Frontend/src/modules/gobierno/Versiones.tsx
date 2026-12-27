import { useId, useState, type FormEvent } from 'react';
import { History } from 'lucide-react';

import { Button } from '@/components/ui/button';
import { Field, FieldError, FieldLabel } from '@/components/ui/field';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Aparecer, Cargando, Fallo, Insignia, Paginacion, Vacio } from './comunes';
import { CAMBIO, CAMPO, corto, formatoFecha, valorVersion } from './etiquetas';
import { useCarga } from './useCarga';
import type { GobiernoClient, TipoVersionable, Version } from './tipos';

type Props = {
  client: GobiernoClient; proyecto: string; tipo: TipoVersionable; recurso: string;
  /** Versión vigente: cuando cambia, la lista se vuelve a cargar. */
  vigente: string; expirada(): void;
};

/** Historial de versiones de un recurso de M3, su contenido y la comparación entre dos versiones. */
export function Versiones(props: Props) {
  const [abierta, setAbierta] = useState(false);
  const id = useId();
  return (
    <section className="flex flex-col gap-2">
      <div className="flex flex-wrap items-center gap-2">
        <h3 className="flex-1 text-sm font-medium">Versiones</h3>
        <Button size="xs" variant="outline" aria-expanded={abierta} aria-controls={abierta ? id : undefined} onClick={() => setAbierta(a => !a)}>
          <History aria-hidden="true" />{abierta ? 'Ocultar versiones' : 'Ver versiones'}
        </Button>
      </div>
      {abierta ? <div id={id}><ListaVersiones {...props} /></div> : null}
    </section>
  );
}

function ListaVersiones({ client, proyecto, tipo, recurso, vigente, expirada }: Props) {
  const [pagina, setPagina] = useState(1);
  const { carga, recargar } = useCarga(`versiones:${proyecto}:${tipo}:${recurso}:${vigente}:${pagina}`,
    s => client.versiones(proyecto, tipo, recurso, pagina, s), expirada);
  if (carga.estado === 'cargando') return <Cargando filas={3} etiqueta="Cargando versiones" />;
  if (carga.estado === 'error') return <Fallo error={carga.error} reintentar={recargar} />;
  const versiones = carga.datos.items;
  if (versiones.length === 0) return <Vacio titulo="Sin versiones registradas" />;
  return (
    <Aparecer className="flex flex-col gap-3">
      <ul className="flex flex-col gap-2" aria-label="Versiones registradas">
        {versiones.map(v => <FilaVersion key={v.id} version={v} vigente={v.id === vigente} />)}
      </ul>
      <Paginacion pagina={pagina} hayMas={carga.datos.hasNext} cambiar={setPagina} />
      {versiones.length > 1
        ? <Comparar key={versiones[0].id} client={client} proyecto={proyecto} tipo={tipo} recurso={recurso} versiones={versiones} expirada={expirada} />
        : <p className="text-sm text-muted-foreground">Solo hay una versión: todavía no hay nada que comparar.</p>}
    </Aparecer>
  );
}

function FilaVersion({ version, vigente }: { version: Version; vigente: boolean }) {
  const [abierta, setAbierta] = useState(false);
  const estado = leerEstado(version.state);
  return (
    <li className="flex flex-col gap-2 rounded-md border bg-background px-3 py-2 text-sm">
      <div className="flex flex-wrap items-center gap-2">
        <span className="font-medium">Versión {version.number}</span>
        {vigente ? <Insignia tono="exito">Vigente</Insignia> : null}
        <span className="text-xs text-muted-foreground">{formatoFecha(version.created_at)} · por {corto(version.actor_id)}</span>
        <Button size="xs" variant="ghost" className="ml-auto" aria-expanded={abierta} onClick={() => setAbierta(a => !a)}>
          {abierta ? 'Ocultar contenido' : 'Ver contenido'}
        </Button>
      </div>
      <p className="text-muted-foreground">Motivo: {version.reason || 'Sin motivo'}</p>
      {abierta
        ? estado
          ? <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1" aria-label={`Contenido de la versión ${version.number}`}>
              {Object.entries(estado).map(([campo, valor]) => (
                <div key={campo} className="contents">
                  <dt className="text-muted-foreground">{CAMPO[campo] ?? campo}</dt>
                  <dd className="break-all">{valorVersion(campo, JSON.stringify(valor))}</dd>
                </div>))}
            </dl>
          : <p className="text-muted-foreground">El contenido de esta versión no se puede mostrar.</p>
        : null}
    </li>
  );
}

function Comparar({ client, proyecto, tipo, recurso, versiones, expirada }: Omit<Props, 'vigente'> & { versiones: Version[] }) {
  const idDesde = useId();
  const idHasta = useId();
  const opciones = versiones.map(v => ({ value: v.id, label: `Versión ${v.number} · ${formatoFecha(v.created_at)}` }));
  const [desde, setDesde] = useState(versiones[1].id);
  const [hasta, setHasta] = useState(versiones[0].id);
  const [error, setError] = useState('');
  const [pedido, setPedido] = useState<{ desde: string; hasta: string } | null>(null);
  function comparar(e: FormEvent) {
    e.preventDefault();
    if (desde === hasta) { setError('Elige dos versiones distintas'); return; }
    setPedido({ desde, hasta });
  }
  const elegir = (cambiar: (v: string) => void) => (v: unknown) => { cambiar(String(v)); setError(''); };
  return (
    <div className="flex flex-col gap-3 rounded-md border bg-background p-3">
      <form className="flex flex-wrap items-end gap-2" onSubmit={comparar} noValidate>
        <Field className="w-auto" data-invalid={error ? true : undefined}>
          <FieldLabel htmlFor={idDesde}>Desde</FieldLabel>
          <Select items={opciones} value={desde} onValueChange={elegir(setDesde)}>
            <SelectTrigger id={idDesde} className="w-60" aria-invalid={error ? true : undefined}><SelectValue /></SelectTrigger>
            <SelectContent>{opciones.map(o => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
          </Select>
        </Field>
        <Field className="w-auto" data-invalid={error ? true : undefined}>
          <FieldLabel htmlFor={idHasta}>Hasta</FieldLabel>
          <Select items={opciones} value={hasta} onValueChange={elegir(setHasta)}>
            <SelectTrigger id={idHasta} className="w-60" aria-invalid={error ? true : undefined}><SelectValue /></SelectTrigger>
            <SelectContent>{opciones.map(o => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
          </Select>
        </Field>
        <Button type="submit" size="sm">Comparar</Button>
        {error ? <FieldError className="basis-full">{error}</FieldError> : null}
      </form>
      {pedido ? <Diferencias key={`${pedido.desde}:${pedido.hasta}`} client={client} proyecto={proyecto} tipo={tipo} recurso={recurso} {...pedido} expirada={expirada} /> : null}
    </div>
  );
}

function Diferencias({ client, proyecto, tipo, recurso, desde, hasta, expirada }: Omit<Props, 'vigente'> & { desde: string; hasta: string }) {
  const { carga, recargar } = useCarga(`comparacion:${proyecto}:${tipo}:${recurso}:${desde}:${hasta}`,
    s => client.compararVersiones(proyecto, tipo, recurso, desde, hasta, s), expirada);
  if (carga.estado === 'cargando') return <Cargando filas={3} etiqueta="Comparando versiones" />;
  if (carga.estado === 'error') return <Fallo error={carga.error} reintentar={recargar} />;
  const { from, to, changes } = carga.datos;
  const titulo = `Cambios de la versión ${from.number} a la ${to.number}`;
  if (changes.length === 0) return <Vacio titulo={titulo}>Las dos versiones tienen el mismo contenido.</Vacio>;
  return (
    <Aparecer className="overflow-x-auto">
      <table className="w-full text-left text-sm" aria-label={titulo}>
        <caption className="mb-2 text-left font-medium">{titulo}</caption>
        <thead className="text-xs text-muted-foreground">
          <tr><th scope="col" className="py-1 pr-3">Campo</th><th scope="col" className="py-1 pr-3">Cambio</th><th scope="col" className="py-1 pr-3">Antes</th><th scope="col" className="py-1">Después</th></tr>
        </thead>
        <tbody className="divide-y">
          {changes.map(c => (
            <tr key={c.field} className="align-top">
              <th scope="row" className="py-2 pr-3 font-medium">{CAMPO[c.field] ?? c.field}</th>
              <td className="py-2 pr-3"><Insignia tono={CAMBIO[c.change_type].tono}>{CAMBIO[c.change_type].texto}</Insignia></td>
              <td className="py-2 pr-3 break-all text-muted-foreground">{valorVersion(c.field, c.old_value)}</td>
              <td className="py-2 break-all">{valorVersion(c.field, c.new_value)}</td>
            </tr>))}
        </tbody>
      </table>
    </Aparecer>
  );
}

function leerEstado(state: string): Record<string, unknown> | null {
  try {
    const v: unknown = JSON.parse(state);
    return v && typeof v === 'object' && !Array.isArray(v) ? v as Record<string, unknown> : null;
  } catch { return null; }
}
