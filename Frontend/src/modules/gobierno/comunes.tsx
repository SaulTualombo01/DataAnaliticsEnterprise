import { motion } from 'motion/react';

import { Badge, type BadgeTone } from '@/components/ui/badge';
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
    <div role="alert" className="flex flex-col gap-3 rounded-xl bg-danger-soft p-5 text-sm">
      <p className="font-medium text-danger">{message(error)}</p>
      {requestId ? <p className="text-muted-foreground">Referencia para soporte: <code>{requestId}</code></p> : null}
      {reintentar ? <Button variant="outline" size="sm" className="self-start" onClick={reintentar}>Volver a intentar</Button> : null}
    </div>
  );
}

export function Vacio({ titulo, children }: { titulo: string; children?: React.ReactNode }) {
  return (
    <div className="flex flex-col items-center px-4 py-12 text-center text-sm">
      <p className="text-base font-semibold text-brand">{titulo}</p>
      {children ? <p className="mt-1 text-muted-foreground">{children}</p> : null}
    </div>
  );
}

export function Aparecer({ children, className }: { children: React.ReactNode; className?: string }) {
  return (
    <motion.div className={className} initial={{ opacity: 0 }} animate={{ opacity: 1 }} transition={{ duration: 0.35, ease: [0.22, 1, 0.36, 1] }}>
      {children}
    </motion.div>
  );
}

const TONOS: Record<Tono, BadgeTone> = { exito: 'success', alerta: 'warning', peligro: 'danger', neutro: 'neutral', info: 'info' };

export function Insignia({ tono, children }: { tono: Tono; children: React.ReactNode }) {
  return <Badge tone={TONOS[tono]}>{children}</Badge>;
}

export function Paginacion({ pagina, hayMas, cambiar }: { pagina: number; hayMas: boolean; cambiar(p: number): void }) {
  if (pagina === 1 && !hayMas) return null;
  return (
    <nav className="mt-5 flex items-center justify-center gap-4 text-sm" aria-label="Paginación">
      <Button size="sm" variant="outline" onClick={() => cambiar(pagina - 1)} disabled={pagina === 1}>Anterior</Button>
      <span className="text-muted-foreground tabular-nums">Página {pagina}</span>
      <Button size="sm" variant="outline" onClick={() => cambiar(pagina + 1)} disabled={!hayMas}>Siguiente</Button>
    </nav>
  );
}
