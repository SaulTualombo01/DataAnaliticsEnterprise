import { useMemo } from 'react';
import { Gobierno } from './Gobierno';
import { createGobiernoClient } from './cliente';

type Props = { proyecto: string | null; permisos: readonly string[]; usuario: string; expirada(): void; elegirProyecto(): void };

/** Vista real de Gobierno dentro del espacio de trabajo: usa la sesión y el proyecto seleccionados en la plataforma. */
export default function GobiernoPlataforma({ proyecto, permisos, usuario, expirada, elegirProyecto }: Props) {
  const client = useMemo(() => createGobiernoClient(), []);
  if (!proyecto) {
    return (
      <section className="notice">
        <h2>Selecciona un proyecto de trabajo</h2>
        <p>El gobierno de datos se consulta dentro de un proyecto en el que participas.</p>
        <button onClick={elegirProyecto}>Elegir proyecto</button>
      </section>
    );
  }
  return <Gobierno key={proyecto} client={client} proyecto={proyecto} permisos={permisos} usuario={usuario} expirada={expirada} />;
}
