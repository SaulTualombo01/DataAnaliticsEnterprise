import { motion } from 'motion/react';
import { CircleAlert, RotateCw } from 'lucide-react';

import { Button } from '@/components/ui/button';
import { Skeleton } from '@/components/ui/skeleton';
import { ApiError, message } from '@/shared/errors';
import { cn } from '@/lib/utils';
import type { Tono } from './etiquetas';

export function Cargando({ filas = 3, etiqueta }: { filas?: number; etiqueta: string }) {
  return (
    <div className="flex flex-col gap-3" role="status" aria-busy="true" aria-label={etiqueta}>
      {Array.from({ length: filas }, (_, i) => <Skeleton key={i} className={cn('h-5', i === 0 ? 'w-1/3' : 'w-full')} />)}
    </div>
  );
}

export function Fallo({ error, reintentar }: { error: unknown; reintentar?: () => void }) {
  const requestId = error instanceof ApiError ? error.requestId : undefined;
  return (
    <div role="alert" className="flex flex-col gap-2 rounded-lg border border-destructive/30 bg-destructive/5 p-4 text-sm">
      <p className="flex items-center gap-2 font-medium text-destructive"><CircleAlert className="size-4" aria-hidden="true" />{message(error)}</p>
      {requestId ? <p className="text-muted-foreground">Referencia para soporte: <code>{requestId}</code></p> : null}
      {reintentar ? <Button variant="outline" size="sm" className="self-start" onClick={reintentar}><RotateCw aria-hidden="true" />Volver a intentar</Button> : null}
    </div>
  );
}

export function Vacio({ titulo, children }: { titulo: string; children?: React.ReactNode }) {
  return (
    <div className="rounded-lg border border-dashed p-6 text-center text-sm">
      <p className="font-medium">{titulo}</p>
      {children ? <p className="mt-1 text-muted-foreground">{children}</p> : null}
    </div>
  );
}

export function Aparecer({ children, className }: { children: React.ReactNode; className?: string }) {
  return (
    <motion.div className={className} initial={{ opacity: 0, y: 6 }} animate={{ opacity: 1, y: 0 }} transition={{ duration: 0.2, ease: 'easeOut' }}>
      {children}
    </motion.div>
  );
}

const TONOS = {
  exito: 'bg-emerald-500/12 text-emerald-700 dark:text-emerald-300',
  alerta: 'bg-amber-500/15 text-amber-800 dark:text-amber-300',
  peligro: 'bg-red-500/12 text-red-700 dark:text-red-300',
  neutro: 'bg-muted text-muted-foreground',
  info: 'bg-sky-500/12 text-sky-700 dark:text-sky-300',
} as const;

export function Insignia({ tono, children }: { tono: Tono; children: React.ReactNode }) {
  return <span className={cn('inline-flex items-center rounded-md px-2 py-0.5 text-xs font-medium whitespace-nowrap', TONOS[tono])}>{children}</span>;
}

export function Paginacion({ pagina, hayMas, cambiar }: { pagina: number; hayMas: boolean; cambiar(p: number): void }) {
  if (pagina === 1 && !hayMas) return null;
  return (
    <nav className="mt-3 flex items-center justify-end gap-2 text-sm" aria-label="Paginación">
      <Button size="sm" variant="outline" onClick={() => cambiar(pagina - 1)} disabled={pagina === 1}>Anterior</Button>
      <span className="text-muted-foreground">Página {pagina}</span>
      <Button size="sm" variant="outline" onClick={() => cambiar(pagina + 1)} disabled={!hayMas}>Siguiente</Button>
    </nav>
  );
}
