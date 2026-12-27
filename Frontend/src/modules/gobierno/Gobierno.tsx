import { useMemo } from 'react';
import { MotionConfig } from 'motion/react';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { Toaster } from '@/components/ui/toast';
import { ActivoTab } from './ActivoTab';
import { AuditoriaTab } from './AuditoriaTab';
import { PoliticasTab } from './PoliticasTab';
import type { GobiernoClient } from './tipos';
import { PERMISOS } from './tipos';
import './gobierno.css';

export type GobiernoProps = {
  client: GobiernoClient;
  proyecto: string;
  permisos: readonly string[];
  usuario: string;
  expirada(): void;
  activoInicial?: string;
};

/** Pantalla de Gobierno (M3). Cada pestaña aparece solo si la función del usuario la permite; el servidor vuelve a comprobarlo. */
export function Gobierno({ client, proyecto, permisos, usuario, expirada, activoInicial }: GobiernoProps) {
  const concedidos = useMemo(() => new Set(permisos), [permisos]);
  const pestanas = [
    concedidos.has(PERMISOS.resumen) ? 'activo' : null,
    concedidos.has(PERMISOS.politicasLeer) ? 'politicas' : null,
    concedidos.has(PERMISOS.auditoria) ? 'auditoria' : null,
  ].filter((p): p is string => p !== null);

  if (pestanas.length === 0) {
    return (
      <section className="notice">
        <h2>Sin acceso a gobierno en este proyecto</h2>
        <p>Tu función actual no incluye permisos de gobierno. Solicita una asignación al administrador de tu empresa.</p>
      </section>
    );
  }
  return (
    <div className="m3-root">
      <MotionConfig reducedMotion="user"><Toaster>
        <Tabs defaultValue={pestanas[0]}>
          <TabsList>
            {pestanas.includes('activo') ? <TabsTrigger value="activo">Activo</TabsTrigger> : null}
            {pestanas.includes('politicas') ? <TabsTrigger value="politicas">Políticas</TabsTrigger> : null}
            {pestanas.includes('auditoria') ? <TabsTrigger value="auditoria">Auditoría</TabsTrigger> : null}
          </TabsList>
          {pestanas.includes('activo')
            ? <TabsContent value="activo"><ActivoTab client={client} proyecto={proyecto} permisos={concedidos} usuario={usuario} expirada={expirada} activoInicial={activoInicial} /></TabsContent>
            : null}
          {pestanas.includes('politicas')
            ? <TabsContent value="politicas"><PoliticasTab client={client} proyecto={proyecto} permisos={concedidos} usuario={usuario} expirada={expirada} /></TabsContent>
            : null}
          {pestanas.includes('auditoria')
            ? <TabsContent value="auditoria"><AuditoriaTab client={client} proyecto={proyecto} expirada={expirada} /></TabsContent>
            : null}
        </Tabs>
      </Toaster></MotionConfig>
    </div>
  );
}
