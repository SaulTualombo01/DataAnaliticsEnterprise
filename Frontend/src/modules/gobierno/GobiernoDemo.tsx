import { useMemo } from 'react';
import { Gobierno } from './Gobierno';
import { DEMO, createGobiernoDemo } from './demo';
import { PERMISOS } from './tipos';

/**
 * Vista de Gobierno en modo demostración: datos sintéticos en memoria, con todos los permisos de
 * Responsable de gobierno. Se monta desde demoViews del registro de módulos.
 */
export default function GobiernoDemo() {
  const client = useMemo(() => createGobiernoDemo(), []);
  return (
    <div className="flex flex-col gap-3">
      <p className="text-sm text-muted-foreground">Demostración con datos sintéticos del proyecto {DEMO.proyectoNombre}. El activo de ejemplo ya está abierto.</p>
      <Gobierno client={client} proyecto={DEMO.proyecto} permisos={Object.values(PERMISOS)} usuario={DEMO.actor}
        expirada={() => undefined} activoInicial={DEMO.activo} />
    </div>
  );
}
