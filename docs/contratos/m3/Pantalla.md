# M3 — Pantalla de Gobierno

Vista del módulo de Gobierno en el contenedor web común (`Frontend/`). Todo su código está en
`Frontend/src/modules/gobierno/`.

## Pestañas

Cada pestaña aparece solo si la función del usuario en el proyecto la permite; el servidor vuelve a
comprobar el permiso en cada operación.

| Pestaña | Permiso | Contenido |
| --- | --- | --- |
| Activo | `m3.history.read` | Abrir un activo por su UUID: cumplimiento, clasificación, responsable, políticas aplicables, resultado por política (`Evaluar ahora` con `m3.compliance.evaluate`), linaje (registro y retiro con `m3.lineage.manage`), ficha de gobierno (edición con `m3.asset_profiles.update`) e historial del activo (además `m3.audit.read`) |
| Políticas | `m3.policies.read` | Lista con búsqueda, estado y categoría; creación (`m3.policies.create`) y cambios de estado con motivo (`m3.policies.lifecycle`). `Ver detalle` abre los datos, reglas y activos de la política; ver la sección siguiente |
| Auditoría | `m3.audit.read` | Eventos del proyecto de todos los módulos, con filtros por acción, resultado y fechas, gráfico de eventos por día y tabla paginada |

Las secciones que el resumen marca en `unauthorized_sections` muestran "Sin permiso" en lugar de datos.

## Detalle de una política

Cada fila de la pestaña Políticas abre un panel con tres secciones. Sin el permiso de una sección, o con la
política `RETIRED`, la sección solo se consulta.

| Sección | Permiso | Operación |
| --- | --- | --- |
| Datos | `m3.policies.update` | `PATCH` con `application/merge-patch+json`: envía solo los campos cambiados; si no cambia nada, no llama a la API |
| Reglas | `m3.policies.rules.manage` | Agregar (`/rules`) y quitar (`/rule-removals`). La clasificación mínima pide el nivel |
| Activos asociados | `m3.policies.assets.manage` | Asociar por UUID (`/assets`) y retirar (`/asset-removals`). No deja asociar dos veces el mismo activo |

Todas piden motivo (1 a 500 caracteres) y envían la revisión leída en `If-Match`. Avisos de error:
412, otra persona cambió la política; 409, nombre repetido o política retirada; 422, responsable sin función
vigente; 404 al asociar, el activo no está en el catálogo de M1. Si el servidor responde sin cambios (regla
o activo ya presentes), el aviso lo dice. Con el backend real, asociar activos depende del adaptador de M1:
mientras M3 use `CatalogoSinModulo1`, el servidor responde 404 para cualquier activo.

## Linaje

En la pestaña Activo, la tarjeta **Linaje** muestra un gráfico por niveles: orígenes a la izquierda, el
activo abierto al centro y destinos a la derecha, con el tipo de relación sobre cada flecha.

- **Mostrar** (orígenes y destinos, solo orígenes o solo destinos) y **Profundidad** (1 a 5 niveles) piden
  `GET /assets/{asset_id}/lineage?direction=…&depth=…`. La vista inicial (ambos sentidos, 1 nivel) usa el
  linaje directo del resumen y no hace otra llamada. Si el servidor marca `truncated`, se avisa.
- Debajo, la lista de relaciones vigentes es la alternativa en texto del gráfico. En celular, el gráfico se
  desplaza en horizontal y se abre centrado en el activo.
- Con `m3.lineage.manage`: **Registrar relación** (sentido respecto del activo abierto, UUID del otro activo,
  tipo, descripción opcional y motivo) y **Retirar** con motivo. Los errores se explican: 404 si el otro
  activo no está en el catálogo, 409 si la relación crearía un ciclo. Antes de enviar, el formulario consulta
  el linaje directo del activo en ese sentido y avisa si la relación ya está vigente; el servidor tampoco la
  duplica. Tras cada cambio se recargan el gráfico y el historial del activo.
- El gráfico se dibuja en SVG con Motion: Recharts no ofrece grafos dirigidos de nodos y flechas.
- Mientras M3 use `CatalogoSinModulo1`, el servidor real responde 404 al registrar cualquier relación. En
  modo demostración el catálogo tiene cinco activos; `b8e1f3a6-2d4c-4e7b-a9f0-6c5d3b2a1e97` sirve para
  registrar una relación nueva y `7c2e1f40-0b8a-4c55-9a1e-3f6d2b8c9e01` como destino provoca un ciclo.

## Versiones

Con `m3.history.read`, el detalle de una política (`gobierno.politica`) y la ficha del activo
(`gobierno.ficha_activo`, con el UUID del activo) tienen un botón `Ver versiones`, que carga solo al abrirse:

- Lista paginada de versiones, de la más reciente a la más antigua, con fecha, autor, motivo y la vigente
  marcada. `Ver contenido` muestra el estado guardado con textos legibles.
- `Comparar` elige `Desde` y `Hasta` (por defecto, la anterior y la última), no admite la misma versión
  dos veces y pide `/comparison?from=…&to=…`. La tabla muestra cada campo como agregado, eliminado o
  modificado, con el valor antes y después.
- Tras guardar un cambio, la lista se vuelve a cargar porque cambia la versión vigente.

## Estructura

| Archivo | Responsabilidad |
| --- | --- |
| `tipos.ts` | Tipos del contrato `gobierno-http.openapi.json` y permisos que condicionan la interfaz |
| `cliente.ts` | Cliente HTTP: sesión `TICSESSION`, CSRF en escrituras, `If-Match` con la revisión, validación de cada respuesta |
| `demo.ts` | Cliente en memoria con datos sintéticos de la misma forma que las respuestas reales |
| `Gobierno.tsx` | Pestañas según permisos, raíz `.m3-root` y avisos (toasts) |
| `ActivoTab.tsx`, `PoliticasTab.tsx`, `AuditoriaTab.tsx` | Cada pestaña |
| `DetallePolitica.tsx` | Panel de una política: datos, reglas y activos |
| `Linaje.tsx` | Gráfico de linaje, relaciones vigentes, registro y retiro |
| `formularios.tsx` | Campos y formularios compartidos por el detalle de política y el linaje |
| `Versiones.tsx` | Historial, contenido y comparación de versiones de una política o una ficha |
| `esquemas.ts` | Validación zod de los formularios de políticas y de linaje, con los límites del backend |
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

- `tests/gobierno.test.tsx` (32): cliente HTTP (CSRF, `If-Match`, `PATCH` de edición, rutas de reglas y
  activos, linaje, versiones y comparación, filtros, validación de contexto, errores sin detalle del servidor, identificadores inválidos),
  pantalla (pestañas por permiso, activo, validación de la ficha y del activo, creación de política, detalle
  de política: reglas, activos, edición y modo solo consulta, linaje con profundidad, registro, ciclo, duplicado y retiro,
  errores de red con reintento en versiones y linaje,
  versiones de la ficha y de una política,
  auditoría) y montaje en el espacio de trabajo
  real (con proyecto y permisos de la sesión, y sin proyecto seleccionado).
- `e2e/gobierno.spec.ts`: recorrido completo en el navegador en modo demostración, sin llamadas a la API,
  incluidos ver el linaje a dos niveles, registrar y retirar una relación, comparar las versiones de la ficha y agregar una regla desde el detalle de una política.
- `e2e/shell.spec.ts` usaba Gobierno como ejemplo de módulo sin integrar; ahora usa Calidad (M2).

Las pruebas de pantalla esperan hasta 20 s por prueba y 3 s por búsqueda, porque el demo simula 450 ms
de red en cada llamada.

### Prueba con el backend real (25-12-2026)

Backend local con PostgreSQL (base dedicada, migraciones V1–V63) y frontend con `npm run dev`. Un usuario
invitado con la función `RESPONSABLE_GOBIERNO` (14 permisos M3) inicia sesión, elige el proyecto y, en
Gobierno, crea, edita, agrega una regla y activa una política, compara sus 4 versiones y consulta la
auditoría con su gráfico. Asociar un activo y abrir la pestaña Activo responden 404, como se espera
mientras M3 use `CatalogoSinModulo1`: ficha, cumplimiento, linaje y versiones de la ficha solo se pueden
probar en modo demostración hasta que entre M1.

## Integración en la plataforma

`platform/Workspace.tsx` (tronco común) monta `GobiernoPlataforma` con carga diferida en la rama
`view==='gobierno'`, igual que hace con el catálogo. Recibe el proyecto seleccionado, los permisos de la
sesión (`grants`), el usuario y el aviso de sesión vencida. Sin proyecto seleccionado pide elegir uno.
Es el único cambio de M3 en ese archivo; se avisó al responsable del tronco.
