import { useId, useState, type FormEvent } from 'react';
import { zodResolver } from '@hookform/resolvers/zod';
import { Controller, useForm, useWatch, type Control, type FieldValues, type Path } from 'react-hook-form';
import type { z } from 'zod';
import { Pencil, Plus } from 'lucide-react';

import { Button } from '@/components/ui/button';
import { Field, FieldDescription, FieldError, FieldGroup, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { toast } from '@/components/ui/toast';
import { ApiError, message } from '@/shared/errors';
import { Aparecer } from './comunes';
import { esquemaActivo, esquemaEdicion, esquemaRegla, motivo } from './esquemas';
import { CATEGORIA, CLASIFICACION, REGLA, textoRegla } from './etiquetas';
import type { CambiosPolitica, GobiernoClient, Politica } from './tipos';
import { CATEGORIAS, CLASIFICACIONES, PERMISOS, TIPOS_REGLA } from './tipos';
import { Versiones } from './Versiones';

type Textos = { exito: string; sinCambio: string; fallo: string };
type Aplicar = (operacion: () => Promise<Politica>, textos: Textos, errores?: Partial<Record<number, string>>) => Promise<boolean>;
type Seccion = { politica: Politica; client: GobiernoClient; proyecto: string; puede: boolean; aplicar: Aplicar };
type Opcion = { value: string; label: string };

const CONFLICTO = 'Otra persona cambió la política. Actualiza la lista y vuelve a intentarlo.';
const RETIRADA = 'La política está retirada y ya no admite cambios.';
const OPCIONES_CATEGORIA = CATEGORIAS.map(c => ({ value: c, label: CATEGORIA[c] }));
const OPCIONES_REGLA = TIPOS_REGLA.map(t => ({ value: t, label: REGLA[t].texto }));
const OPCIONES_CLASIFICACION = CLASIFICACIONES.map(c => ({ value: c, label: CLASIFICACION[c] }));

/** Edición de una política: datos, reglas y activos. Cada cambio pide motivo y envía la revisión leída. */
export function DetallePolitica({ politica, client, proyecto, permisos, cambiada, expirada, id }: {
  politica: Politica; client: GobiernoClient; proyecto: string; permisos: ReadonlySet<string>; cambiada(p: Politica): void; expirada(): void; id: string;
}) {
  const editable = politica.status !== 'RETIRED';
  const aplicar: Aplicar = async (operacion, textos, errores = {}) => {
    try {
      const p = await operacion();
      cambiada(p);
      toast.add(p.revision === politica.revision ? { type: 'info', title: textos.sinCambio } : { type: 'success', title: textos.exito, description: p.name });
      return true;
    } catch (e) {
      const status = e instanceof ApiError ? e.status : 0;
      toast.add({ type: 'error', title: textos.fallo, description: errores[status] ?? (status === 412 ? CONFLICTO : status === 409 ? RETIRADA : message(e)) });
      return false;
    }
  };
  const seccion = (permiso: string): Seccion => ({ politica, client, proyecto, puede: editable && permisos.has(permiso), aplicar });

  return (
    <Aparecer>
      <div id={id} className="flex flex-col gap-4 rounded-lg border bg-muted/30 p-3">
        {editable ? null : <p className="text-sm text-muted-foreground">{RETIRADA}</p>}
        <Datos {...seccion(PERMISOS.politicasEditar)} />
        <Reglas {...seccion(PERMISOS.politicasReglas)} />
        <Activos {...seccion(PERMISOS.politicasActivos)} />
        {permisos.has(PERMISOS.resumen)
          ? <Versiones client={client} proyecto={proyecto} tipo="gobierno.politica" recurso={politica.id} vigente={politica.current_version_id} expirada={expirada} />
          : null}
      </div>
    </Aparecer>
  );
}

function Encabezado({ titulo, children }: { titulo: string; children?: React.ReactNode }) {
  return <div className="flex flex-wrap items-center gap-2"><h3 className="flex-1 text-sm font-medium">{titulo}</h3>{children}</div>;
}

function Datos({ politica, client, proyecto, puede, aplicar }: Seccion) {
  const [editando, setEditando] = useState(false);
  return (
    <section className="flex flex-col gap-2">
      <Encabezado titulo="Datos">
        {puede && !editando ? <Button size="xs" variant="outline" onClick={() => setEditando(true)}><Pencil aria-hidden="true" />Editar datos</Button> : null}
      </Encabezado>
      {editando
        ? <FormEdicion politica={politica} client={client} proyecto={proyecto} aplicar={aplicar} cerrar={() => setEditando(false)} />
        : <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-1 text-sm">
            <dt className="text-muted-foreground">Descripción</dt><dd>{politica.description || 'Sin descripción'}</dd>
            <dt className="text-muted-foreground">Responsable</dt><dd><code className="text-xs break-all">{politica.owner_id}</code></dd>
            <dt className="text-muted-foreground">Revisión</dt><dd>{politica.revision}</dd>
          </dl>}
    </section>
  );
}

function FormEdicion({ politica, client, proyecto, aplicar, cerrar }: Omit<Seccion, 'puede'> & { cerrar(): void }) {
  const form = useForm<z.input<typeof esquemaEdicion>>({
    resolver: zodResolver(esquemaEdicion), mode: 'onChange',
    defaultValues: { name: politica.name, description: politica.description, category: politica.category, owner_id: politica.owner_id, reason: '' },
  });
  async function enviar(datos: z.input<typeof esquemaEdicion>) {
    const v = esquemaEdicion.parse(datos);
    const cambios: CambiosPolitica = { reason: v.reason };
    if (v.name !== politica.name) cambios.name = v.name;
    if ((v.description || null) !== (politica.description || null)) cambios.description = v.description || null;
    if (v.category !== politica.category) cambios.category = v.category;
    if (v.owner_id !== politica.owner_id) cambios.owner_id = v.owner_id;
    if (Object.keys(cambios).length === 1) { form.setError('root', { message: 'No cambiaste ningún dato.' }); return; }
    const ok = await aplicar(() => client.editarPolitica(proyecto, politica, cambios),
      { exito: 'Política actualizada', sinCambio: 'No había cambios que guardar', fallo: 'No se pudo guardar la política' },
      { 409: 'Ya existe otra política con ese nombre, o la política fue retirada.', 422: 'El responsable debe tener una función vigente en el proyecto.' });
    if (ok) cerrar();
  }
  return (
    <Formulario enviar={form.handleSubmit(enviar)} enviando={form.formState.isSubmitting} accion="Guardar cambios" cerrar={cerrar} error={form.formState.errors.root?.message}>
      <CampoTexto control={form.control} name="name" etiqueta="Nombre" />
      <CampoTexto control={form.control} name="description" etiqueta="Descripción (opcional)" />
      <CampoLista control={form.control} name="category" etiqueta="Categoría" opciones={OPCIONES_CATEGORIA} />
      <CampoTexto control={form.control} name="owner_id" etiqueta="Responsable (UUID)" ayuda="Debe tener una función vigente en el proyecto." />
      <CampoTexto control={form.control} name="reason" etiqueta="Motivo del cambio" />
    </Formulario>
  );
}

function Reglas({ politica, client, proyecto, puede, aplicar }: Seccion) {
  const [quitando, setQuitando] = useState<string | null>(null);
  const [agregando, setAgregando] = useState(false);
  return (
    <section className="flex flex-col gap-2">
      <Encabezado titulo="Reglas">
        {puede && !agregando ? <Button size="xs" variant="outline" onClick={() => setAgregando(true)}><Plus aria-hidden="true" />Agregar regla</Button> : null}
      </Encabezado>
      {politica.rules.length === 0
        ? <p className="text-sm text-muted-foreground">Sin reglas: al evaluarla, la política no aplica.</p>
        : <ul className="flex flex-col gap-2" aria-label="Reglas de la política">{politica.rules.map(r => (
            <li key={r.id} className="flex flex-col gap-2 rounded-md border bg-background px-3 py-2">
              <div className="flex items-center gap-2">
                <span className="flex-1 text-sm">{textoRegla(r)}</span>
                {puede && quitando !== r.id
                  ? <Button size="xs" variant="ghost" aria-label={`Quitar la regla ${textoRegla(r)}`} onClick={() => setQuitando(r.id)}>Quitar</Button> : null}
              </div>
              {quitando === r.id
                ? <ConMotivo etiqueta="Motivo para quitar la regla" accion="Quitar regla" cerrar={() => setQuitando(null)}
                    ejecutar={reason => aplicar(() => client.quitarRegla(proyecto, politica, r.id, reason),
                      { exito: 'Regla quitada', sinCambio: 'La regla ya no estaba', fallo: 'No se pudo quitar la regla' },
                      { 404: 'La regla ya no está en la política. Actualiza la lista.' })} />
                : null}
            </li>))}
          </ul>}
      {agregando ? <FormRegla politica={politica} client={client} proyecto={proyecto} aplicar={aplicar} cerrar={() => setAgregando(false)} /> : null}
    </section>
  );
}

function FormRegla({ politica, client, proyecto, aplicar, cerrar }: Omit<Seccion, 'puede'> & { cerrar(): void }) {
  const form = useForm<z.input<typeof esquemaRegla>>({ resolver: zodResolver(esquemaRegla), mode: 'onChange', defaultValues: { type: undefined, parameter: null, reason: '' } });
  const tipo = useWatch({ control: form.control, name: 'type' });
  async function enviar(datos: z.input<typeof esquemaRegla>) {
    const v = esquemaRegla.parse(datos);
    const ok = await aplicar(() => client.agregarRegla(proyecto, politica, { type: v.type, parameter: v.type === 'CLASIFICACION_MINIMA' ? v.parameter : null, reason: v.reason }),
      { exito: 'Regla agregada', sinCambio: 'La política ya tenía esa regla', fallo: 'No se pudo agregar la regla' },
      { 422: 'Revisa el tipo de regla y su clasificación.' });
    if (ok) cerrar();
  }
  return (
    <Formulario enviar={form.handleSubmit(enviar)} enviando={form.formState.isSubmitting} accion="Guardar regla" cerrar={cerrar}>
      <CampoLista control={form.control} name="type" etiqueta="Tipo de regla" opciones={OPCIONES_REGLA} ayuda={tipo ? REGLA[tipo].ayuda : undefined} />
      {tipo === 'CLASIFICACION_MINIMA' ? <CampoLista control={form.control} name="parameter" etiqueta="Clasificación mínima" opciones={OPCIONES_CLASIFICACION} /> : null}
      <CampoTexto control={form.control} name="reason" etiqueta="Motivo del cambio" />
    </Formulario>
  );
}

function Activos({ politica, client, proyecto, puede, aplicar }: Seccion) {
  const [retirando, setRetirando] = useState<string | null>(null);
  const [asociando, setAsociando] = useState(false);
  return (
    <section className="flex flex-col gap-2">
      <Encabezado titulo="Activos asociados">
        {puede && !asociando ? <Button size="xs" variant="outline" onClick={() => setAsociando(true)}><Plus aria-hidden="true" />Asociar activo</Button> : null}
      </Encabezado>
      {politica.asset_ids.length === 0
        ? <p className="text-sm text-muted-foreground">Sin activos: la política no se aplica a ningún activo.</p>
        : <ul className="flex flex-col gap-2" aria-label="Activos de la política">{politica.asset_ids.map(a => (
            <li key={a} className="flex flex-col gap-2 rounded-md border bg-background px-3 py-2">
              <div className="flex items-center gap-2">
                <code className="flex-1 text-xs break-all">{a}</code>
                {puede && retirando !== a
                  ? <Button size="xs" variant="ghost" aria-label={`Retirar el activo ${a}`} onClick={() => setRetirando(a)}>Retirar</Button> : null}
              </div>
              {retirando === a
                ? <ConMotivo etiqueta="Motivo para retirar el activo" accion="Retirar activo" cerrar={() => setRetirando(null)}
                    ejecutar={reason => aplicar(() => client.retirarActivo(proyecto, politica, a, reason),
                      { exito: 'Activo retirado de la política', sinCambio: 'El activo ya no estaba asociado', fallo: 'No se pudo retirar el activo' })} />
                : null}
            </li>))}
          </ul>}
      {asociando ? <FormActivo politica={politica} client={client} proyecto={proyecto} aplicar={aplicar} cerrar={() => setAsociando(false)} /> : null}
    </section>
  );
}

function FormActivo({ politica, client, proyecto, aplicar, cerrar }: Omit<Seccion, 'puede'> & { cerrar(): void }) {
  const form = useForm<z.input<typeof esquemaActivo>>({ resolver: zodResolver(esquemaActivo), mode: 'onChange', defaultValues: { asset_id: '', reason: '' } });
  async function enviar(datos: z.input<typeof esquemaActivo>) {
    const v = esquemaActivo.parse(datos);
    if (politica.asset_ids.includes(v.asset_id)) { form.setError('asset_id', { message: 'Ese activo ya está asociado a la política' }); return; }
    const ok = await aplicar(() => client.asociarActivo(proyecto, politica, v.asset_id, v.reason),
      { exito: 'Activo asociado a la política', sinCambio: 'El activo ya estaba asociado', fallo: 'No se pudo asociar el activo' },
      { 404: 'El activo no existe en el catálogo de M1 de este proyecto.' });
    if (ok) cerrar();
  }
  return (
    <Formulario enviar={form.handleSubmit(enviar)} enviando={form.formState.isSubmitting} accion="Guardar asociación" cerrar={cerrar}>
      <CampoTexto control={form.control} name="asset_id" etiqueta="Activo (UUID)" ayuda="Debe estar registrado en el catálogo de M1 del proyecto." />
      <CampoTexto control={form.control} name="reason" etiqueta="Motivo del cambio" />
    </Formulario>
  );
}

function Formulario({ enviar, enviando, accion, cerrar, error, children }: {
  enviar(e?: React.BaseSyntheticEvent): Promise<void>; enviando: boolean; accion: string; cerrar(): void; error?: string; children: React.ReactNode;
}) {
  return (
    <Aparecer>
      <form onSubmit={enviar} noValidate className="rounded-md border bg-background p-3">
        <FieldGroup className="gap-3">
          {children}
          {error ? <p role="alert" className="text-sm text-destructive">{error}</p> : null}
          <div className="flex gap-2">
            <Button type="submit" size="sm" disabled={enviando}>{enviando ? 'Guardando…' : accion}</Button>
            <Button type="button" size="sm" variant="ghost" onClick={cerrar}>Cancelar</Button>
          </div>
        </FieldGroup>
      </form>
    </Aparecer>
  );
}

function CampoTexto<T extends FieldValues>({ control, name, etiqueta, ayuda }: { control: Control<T>; name: Path<T>; etiqueta: string; ayuda?: string }) {
  const id = useId();
  return (
    <Controller name={name} control={control} render={({ field, fieldState }) => (
      <Field data-invalid={fieldState.invalid || undefined}>
        <FieldLabel htmlFor={id}>{etiqueta}</FieldLabel>
        <Input {...field} value={field.value ?? ''} id={id} spellCheck={false} aria-invalid={fieldState.invalid || undefined} />
        {ayuda ? <FieldDescription>{ayuda}</FieldDescription> : null}
        {fieldState.error ? <FieldError>{fieldState.error.message}</FieldError> : null}
      </Field>)} />
  );
}

function CampoLista<T extends FieldValues>({ control, name, etiqueta, opciones, ayuda }: {
  control: Control<T>; name: Path<T>; etiqueta: string; opciones: Opcion[]; ayuda?: string;
}) {
  const id = useId();
  return (
    <Controller name={name} control={control} render={({ field, fieldState }) => (
      <Field data-invalid={fieldState.invalid || undefined}>
        <FieldLabel htmlFor={id}>{etiqueta}</FieldLabel>
        <Select items={opciones} value={field.value ?? null} onValueChange={field.onChange}>
          <SelectTrigger id={id} className="w-60" aria-invalid={fieldState.invalid || undefined}><SelectValue placeholder="Elige una opción" /></SelectTrigger>
          <SelectContent>{opciones.map(o => <SelectItem key={o.value} value={o.value}>{o.label}</SelectItem>)}</SelectContent>
        </Select>
        {ayuda ? <FieldDescription>{ayuda}</FieldDescription> : null}
        {fieldState.error ? <FieldError>{fieldState.error.message}</FieldError> : null}
      </Field>)} />
  );
}

function ConMotivo({ etiqueta, accion, ejecutar, cerrar }: { etiqueta: string; accion: string; ejecutar(motivo: string): Promise<boolean>; cerrar(): void }) {
  const id = useId();
  const [valor, setValor] = useState('');
  const [error, setError] = useState('');
  const [enviando, setEnviando] = useState(false);
  async function confirmar(e: FormEvent) {
    e.preventDefault();
    const r = motivo.safeParse(valor);
    if (!r.success) { setError(r.error.issues[0].message); return; }
    setEnviando(true);
    const ok = await ejecutar(r.data);
    setEnviando(false);
    if (ok) cerrar();
  }
  return (
    <form className="flex flex-wrap items-end gap-2" onSubmit={e => void confirmar(e)} noValidate>
      <Field className="min-w-56 flex-1" data-invalid={error ? true : undefined}>
        <FieldLabel htmlFor={id}>{etiqueta}</FieldLabel>
        <Input id={id} value={valor} maxLength={500} autoFocus aria-invalid={error ? true : undefined} onChange={e => { setValor(e.target.value); setError(''); }} />
        {error ? <FieldError>{error}</FieldError> : null}
      </Field>
      <Button type="submit" size="sm" variant="destructive" disabled={enviando}>{enviando ? 'Guardando…' : accion}</Button>
      <Button type="button" size="sm" variant="ghost" onClick={cerrar}>Cancelar</Button>
    </form>
  );
}
