import { lazy } from 'react';
import type { ComponentType, LazyExoticComponent } from 'react';

// Each module registers its label and view here; business state stays inside its module.
export const modules = [
  { id: 'catalogo', code: 'M1', label: 'Catálogo', title: 'Catálogo de datos', description: 'Estructura, procedencia y diccionario de tus activos.' },
  { id: 'calidad', code: 'M2', label: 'Calidad', title: 'Calidad de datos', description: 'Reglas y resultados de evaluación.' },
  { id: 'gobierno', code: 'M3', label: 'Gobierno', title: 'Gobierno de datos', description: 'Políticas e historial de gobierno.' },
  { id: 'analitica', code: 'M4', label: 'Analítica', title: 'Analítica empresarial', description: 'Indicadores y reportes autorizados.' },
] as const;
export type ModuleId = typeof modules[number]['id'];
export const CalidadView = lazy(() => import('./calidad/Calidad').then(module => ({default: module.Calidad})));

// Vista real de M4 (modo producción): se monta dentro de Workspace cuando se selecciona Analítica.
// M4 en demostración sigue usando Analitica.tsx (indicadores sintéticos).
export const AnaliticaPlataformaView = lazy(() => import('./analitica/AnaliticaPlataforma').then(module => ({default: module.AnaliticaPlataforma})));

// Vistas cargadas solo en demostración: M4 aún muestra indicadores sintéticos.
export const demoViews: Partial<Record<ModuleId, LazyExoticComponent<ComponentType>>> = {
  gobierno: lazy(() => import('./gobierno/GobiernoDemo')),
  analitica: lazy(() => import('./analitica/Analitica')),
};
