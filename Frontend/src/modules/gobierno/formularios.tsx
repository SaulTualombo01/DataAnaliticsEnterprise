import { useId, useState, type FormEvent } from 'react';
import { Controller, type Control, type FieldValues, type Path } from 'react-hook-form';

import { Button } from '@/components/ui/button';
import { Field, FieldDescription, FieldError, FieldGroup, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Aparecer } from './comunes';
import { motivo } from './esquemas';

export type Opcion = { value: string; label: string };

export function Formulario({ enviar, enviando, accion, cerrar, error, children }: {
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

export function CampoTexto<T extends FieldValues>({ control, name, etiqueta, ayuda }: { control: Control<T>; name: Path<T>; etiqueta: string; ayuda?: string }) {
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

export function CampoLista<T extends FieldValues>({ control, name, etiqueta, opciones, ayuda }: {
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

export function ConMotivo({ etiqueta, accion, ejecutar, cerrar }: { etiqueta: string; accion: string; ejecutar(motivo: string): Promise<boolean>; cerrar(): void }) {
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
