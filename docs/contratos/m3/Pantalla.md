# M3 — Pantalla de Gobierno

Vista del módulo de Gobierno en el contenedor web común (`Frontend/`). Todo su código está en
`Frontend/src/modules/gobierno/`.

## Pestañas

Cada pestaña aparece solo si la función del usuario en el proyecto la permite; el servidor vuelve a
comprobar el permiso en cada operación.

| Pestaña | Permiso | Contenido |
| --- | --- | --- |
| Activo | `m3.history.read` | Abrir un activo por su UUID: cumplimiento, clasificación, responsable, políticas aplicables, resultado por política (`Evaluar ahora` con `m3.compliance.evaluate`), linaje directo, ficha de gobierno (edición con `m3.asset_profiles.update`) e historial del activo (además `m3.audit.read`) |
| Políticas | `m3.policies.read` | Lista con búsqueda, estado y categoría; creación (`m3.policies.create`) y cambios de estado con motivo (`m3.policies.lifecycle`) |
| Auditoría | `m3.audit.read` | Eventos del proyecto de todos los módulos, con filtros por acción, resultado y fechas, gráfico de eventos por día y tabla paginada |

Las secciones que el resumen marca en `unauthorized_sections` muestran "Sin permiso" en lugar de datos.

## Estructura

| Archivo | Responsabilidad |
| --- | --- |
| `tipos.ts` | Tipos del contrato `gobierno-http.openapi.json` y permisos que condicionan la interfaz |
| `cliente.ts` | Cliente HTTP: sesión `TICSESSION`, CSRF en escrituras, `If-Match` con la revisión, validación de cada respuesta |
| `demo.ts` | Cliente en memoria con datos sintéticos de la misma forma que las respuestas reales |
| `Gobierno.tsx` | Pestañas según permisos, raíz `.m3-root` y avisos (toasts) |
| `ActivoTab.tsx`, `PoliticasTab.tsx`, `AuditoriaTab.tsx` | Cada pestaña |
| `comunes.tsx`, `etiquetas.ts`, `useCarga.ts` | Componentes compartidos, textos en español y carga cancelable |
| `GobiernoDemo.tsx` | Vista del modo demostración (registrada en `modules/registry.ts`) |
| `GobiernoPlataforma.tsx` | Vista real dentro del espacio de trabajo, con el proyecto y los permisos seleccionados |
| `gobierno.css` | Base de Tailwind limitada a `.m3-root`, como `.m4-root` en analítica |

Sigue el `CLAUDE.md` del equipo: Tailwind con Shadcn, Recharts, Motion, esqueletos de carga, avisos y
validación de formularios en tiempo real (react-hook-form con zod).

## Cómo verla

Modo demostración, sin backend:

```powershell
cd Frontend
npm ci
npm run dev:demo
```

Abrir `http://127.0.0.1:5173/` y elegir **M3 Gobierno**. El activo de ejemplo ya está abierto.

## Pruebas

- `tests/gobierno.test.tsx` (14): cliente HTTP (CSRF, `If-Match`, filtros, validación de contexto, errores
  sin detalle del servidor, identificadores inválidos) y pantalla (pestañas por permiso, activo, validación
  de la ficha y del activo, creación de política, auditoría) y montaje en el espacio de trabajo real
  (con proyecto y permisos de la sesión, y sin proyecto seleccionado).
- `e2e/gobierno.spec.ts`: recorrido completo en el navegador en modo demostración, sin llamadas a la API.
- `e2e/shell.spec.ts` usaba Gobierno como ejemplo de módulo sin integrar; ahora usa Calidad (M2).

## Integración en la plataforma

`platform/Workspace.tsx` (tronco común) monta `GobiernoPlataforma` con carga diferida en la rama
`view==='gobierno'`, igual que hace con el catálogo. Recibe el proyecto seleccionado, los permisos de la
sesión (`grants`), el usuario y el aviso de sesión vencida. Sin proyecto seleccionado pide elegir uno.
Es el único cambio de M3 en ese archivo; se avisó al responsable del tronco.
