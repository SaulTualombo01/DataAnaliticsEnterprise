import { useCallback, useEffect, useState } from 'react';
import { aborted, ApiError } from '@/shared/errors';

export type Carga<T> = { estado: 'cargando' } | { estado: 'error'; error: unknown } | { estado: 'listo'; datos: T };

/** Carga cancelable: al cambiar la clave se descarta la respuesta anterior. Un 401 avisa a la plataforma. */
export function useCarga<T>(clave: string, cargar: (signal: AbortSignal) => Promise<T>, expirada: () => void) {
  const [carga, setCarga] = useState<Carga<T>>({ estado: 'cargando' });
  const [intento, setIntento] = useState(0);
  useEffect(() => {
    const control = new AbortController();
    setCarga({ estado: 'cargando' });
    cargar(control.signal).then(datos => { if (!control.signal.aborted) setCarga({ estado: 'listo', datos }); }).catch(error => {
      if (aborted(error) || control.signal.aborted) return;
      if (error instanceof ApiError && error.status === 401) expirada();
      setCarga({ estado: 'error', error });
    });
    return () => control.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps -- la clave resume las dependencias de la consulta
  }, [clave, intento]);
  const recargar = useCallback(() => setIntento(n => n + 1), []);
  return { carga, recargar, setCarga };
}
