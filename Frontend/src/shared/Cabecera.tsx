import type { ReactNode } from 'react';
import { Brand } from './Brand';
import { Pastilla, Titular } from './movimiento';
import { BotonTema } from './tema';

export type Seccion = { id: string; label: string; code?: string };

/** Menú lateral con la pieza que se desliza. En el celular el menú baja al borde inferior. */
export function MenuLateral({ secciones, activa, elegir, nota }: {
  secciones: readonly Seccion[]; activa: string; elegir(id: string): void; nota: { titulo: string; texto: string };
}) {
  return (
    <aside className="sidebar">
      <Brand />
      <nav className="main-nav" aria-label="Componentes de la plataforma">
        <Pastilla activa={activa} />
        {secciones.map(s => (
          <button key={s.id} type="button" className="nav-item" aria-current={activa === s.id ? 'page' : undefined} onClick={() => elegir(s.id)}>
            {s.code ? <span className="sr-only">{s.code} </span> : null}{s.label}
          </button>))}
      </nav>
      <div className="sidebar-note"><strong>{nota.titulo}</strong><p>{nota.texto}</p></div>
    </aside>
  );
}

/** Barra superior con la cuenta. La marca solo aparece aquí en el celular. */
export function BarraCuenta({ usuario, children }: { usuario: string; children: ReactNode }) {
  return (
    <header className="topbar">
      <Brand />
      <div className="account"><span>{usuario}</span><BotonTema />{children}</div>
    </header>
  );
}

/** Título de la vista, con la organización y el proyecto de trabajo al lado. */
export function EncabezadoVista({ id, titulo, descripcion, organizacion, proyecto, codigo }: {
  id?: string; titulo: string; descripcion?: string; organizacion: string; proyecto: string; codigo?: string;
}) {
  return (
    <div className="page-heading">
      <div>
        <h1 id={id} tabIndex={id ? -1 : undefined} aria-label={titulo}><Titular key={titulo} texto={titulo} /></h1>
        <p>{descripcion}</p>
      </div>
      <div className="page-context">
        <div><span className="context-label">{organizacion}</span><strong>{proyecto}</strong></div>
        {codigo ? <span className="module-label">{codigo}</span> : null}
      </div>
    </div>
  );
}
