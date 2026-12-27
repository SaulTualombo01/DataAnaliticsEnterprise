import { useSyncExternalStore } from 'react';
import { Moon, Sun } from 'lucide-react';

const CLAVE = 'tema';
const CAMBIO = 'cambio-de-tema';

const esOscuro = () => document.documentElement.classList.contains('dark');

function aplicar(oscuro: boolean) {
  document.documentElement.classList.toggle('dark', oscuro);
  window.dispatchEvent(new Event(CAMBIO));
}

function eleccion() {
  try { return localStorage.getItem(CLAVE); } catch { return null; }
}

function guardar(oscuro: boolean) {
  try { localStorage.setItem(CLAVE, oscuro ? 'oscuro' : 'claro'); } catch { /* El modo dura hasta recargar. */ }
}

function suscribir(avisar: () => void) {
  const equipo = window.matchMedia?.('(prefers-color-scheme: dark)');
  const seguirEquipo = (evento: MediaQueryListEvent) => { if (!eleccion()) aplicar(evento.matches); };
  const seguirPestana = (evento: StorageEvent) => { if (evento.key === CLAVE && evento.newValue) aplicar(evento.newValue === 'oscuro'); };
  window.addEventListener(CAMBIO, avisar);
  window.addEventListener('storage', seguirPestana);
  equipo?.addEventListener('change', seguirEquipo);
  return () => {
    window.removeEventListener(CAMBIO, avisar);
    window.removeEventListener('storage', seguirPestana);
    equipo?.removeEventListener('change', seguirEquipo);
  };
}

/** Cambia entre modo claro y oscuro. Sin elección guardada, la aplicación sigue el modo del equipo. */
export function BotonTema() {
  const oscuro = useSyncExternalStore(suscribir, esOscuro);
  const texto = oscuro ? 'Cambiar a modo claro' : 'Cambiar a modo oscuro';
  const Icono = oscuro ? Sun : Moon;
  return (
    <button type="button" className="secondary theme-toggle" aria-label={texto} title={texto}
      onClick={() => { guardar(!oscuro); aplicar(!oscuro); }}>
      <Icono aria-hidden="true" />
    </button>
  );
}
