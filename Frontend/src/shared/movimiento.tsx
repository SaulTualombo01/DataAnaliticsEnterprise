import { useEffect, useLayoutEffect, useRef } from 'react';
import type { CSSProperties, PointerEvent, ReactNode } from 'react';
import { animate, motion, useReducedMotion, useSpring } from 'motion/react';

/** Cápsula de fondo que se desliza hasta el elemento con aria-current dentro de su contenedor. */
export function Pastilla({ activa }: { activa: string }) {
  const pieza = useRef<HTMLSpanElement>(null);
  useLayoutEffect(() => {
    const span = pieza.current, barra = span?.parentElement;
    const elegido = barra?.querySelector<HTMLElement>('[aria-current=page]');
    if (!span || !barra) return;
    if (!elegido) { delete span.dataset.ready; return; }
    const colocar = () => {
      span.style.left = `${elegido.offsetLeft}px`;
      span.style.top = `${elegido.offsetTop}px`;
      span.style.right = `${barra.clientWidth - elegido.offsetLeft - elegido.offsetWidth}px`;
      span.style.bottom = `${barra.clientHeight - elegido.offsetTop - elegido.offsetHeight}px`;
    };
    if (span.dataset.ready !== undefined) {
      const dx = elegido.offsetLeft - span.offsetLeft, dy = elegido.offsetTop - span.offsetTop;
      span.dataset.move = Math.abs(dx) >= Math.abs(dy) ? (dx > 0 ? 'right' : 'left') : (dy > 0 ? 'down' : 'up');
    }
    colocar();
    span.dataset.ready = '';
    if (barra.scrollWidth > barra.clientWidth) barra.scrollLeft = elegido.offsetLeft - (barra.clientWidth - elegido.offsetWidth) / 2;
    if (typeof ResizeObserver === 'undefined') return;
    let inicial = true;
    const observador = new ResizeObserver(() => {
      if (inicial) { inicial = false; return; }
      delete span.dataset.move;
      colocar();
    });
    observador.observe(barra);
    observador.observe(elegido);
    return () => observador.disconnect();
  }, [activa]);
  return <span ref={pieza} className="pill-slider" aria-hidden="true" />;
}

/** Texto del título con las letras en cascada. El h1 que lo contiene lleva el nombre accesible. */
export function Titular({ texto }: { texto: string }) {
  const palabras = texto.split(' ');
  return (
    <span className="headline" aria-hidden="true">
      {palabras.map((palabra, n) => {
        const previas = palabras.slice(0, n).join('').length;
        return (
          <span key={n}>{n ? ' ' : ''}<span className="headline-word">
            {[...palabra].map((letra, i) => <span key={i} className="headline-letter" style={{ '--i': previas + i } as CSSProperties}>{letra}</span>)}
          </span></span>
        );
      })}
    </span>
  );
}

/** Número que cuenta hasta su valor al aparecer y cuando cambia. */
export function Numero({ valor, formato = String }: { valor: number; formato?: (n: number) => string }) {
  const texto = useRef<HTMLSpanElement>(null);
  const anterior = useRef(0);
  const formatear = useRef(formato);
  useEffect(() => { formatear.current = formato; });
  useLayoutEffect(() => {
    const nodo = texto.current;
    if (!nodo || !window.matchMedia || window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
    const mostrar = (n: number) => { nodo.textContent = formatear.current(Number.isInteger(valor) ? Math.round(n) : n); };
    mostrar(anterior.current);
    const cuenta = animate(anterior.current, valor, {
      duration: 1.2,
      ease: [0.22, 1, 0.36, 1],
      onUpdate: n => { anterior.current = n; mostrar(n); },
    });
    return () => cuenta.stop();
  }, [valor]);
  return <span ref={texto} className="tabular-nums">{formato(valor)}</span>;
}

/** Envuelve un botón principal para que siga un poco al cursor. Solo con ratón. */
export function Iman({ children }: { children: ReactNode }) {
  const quieto = useReducedMotion();
  const x = useSpring(0, { stiffness: 220, damping: 18 });
  const y = useSpring(0, { stiffness: 220, damping: 18 });
  function seguir(e: PointerEvent<HTMLSpanElement>) {
    if (quieto || e.pointerType !== 'mouse') return;
    const r = e.currentTarget.getBoundingClientRect();
    x.set((e.clientX - r.left - r.width / 2) * 0.2);
    y.set((e.clientY - r.top - r.height / 2) * 0.28);
  }
  return <motion.span className="magnet" style={{ x, y }} onPointerMove={seguir} onPointerLeave={() => { x.set(0); y.set(0); }}>{children}</motion.span>;
}
