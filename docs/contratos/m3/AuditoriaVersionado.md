# M3 — Auditoría y versiones

Describe lo implementado en el código; si cambia el código, se actualiza este archivo.
Desde `V63` la auditoría y las versiones de M3 usan **el mismo registro que el tronco común**:
`auditoria.evento` y `versionado.version_recurso`.

## Estructura del módulo

Igual que el tronco común: un subcomponente por carpeta, con su API pública en la raíz y
su implementación privada en `internal/{aplicacion,dominio,infraestructura,presentacion}`.

```
org.dataanaliticsent.Gobierno
├── auditoria/   AuditoriaApi            + internal/
├── versionado/  VersionadoApi, ConflictoVersionException + internal/
└── comun/       Pagina, PermisosGobierno, AccesoDenegadoGobiernoException,
                 PuertoIdentidad, PuertoAutorizacion, PuertoCorrelacion, PuertoParticipantes,
                 RepresentacionCanonica, ReglasAuditoria + internal/infraestructura
```

`comun` reúne lo que comparten los subcomponentes de M3. Ningún subcomponente importa el
`internal` de otro.

## API Java pública

Los demás módulos usan solo estas interfaces y sus records; nada de `internal`.

| Interfaz | Operación | Permiso |
| --- | --- | --- |
| `AuditoriaApi` | `registrar(EventoNuevo)` → UUID del evento | Ninguno: el módulo que llama ya autorizó su operación |
| `AuditoriaApi` | `consultar(Filtro, page, pageSize)` → `Pagina<Evento>` | `m3.audit.read` en el proyecto |
| `VersionadoApi` | `versionar(SolicitudVersion)` → `ResultadoVersion` | Ninguno, igual que `registrar` |
| `VersionadoApi` | `historial(proyecto, tipo, recurso, page, pageSize)` | `m3.history.read`; solo tipos `gobierno.*` |
| `VersionadoApi` | `version(proyecto, tipo, recurso, versionId)` | `m3.history.read`; solo tipos `gobierno.*` |

## Reglas implementadas

**Auditoría**
- El servidor genera `id` y `occurred_at` (UTC, microsegundos). El llamador no los elige.
- `request_id`: si el llamador no lo informa, se usa la correlación de la operación del tronco
  (`CorrelacionOperacionApi`, la misma de la cabecera `X-Request-Id`). Así un evento se enlaza con
  la respuesta HTTP y con los registros técnicos de esa petición.
- `organization_id`: si el evento tiene proyecto y no informa empresa, se toma la del proyecto.
- Actor `USER` o `SERVICE` con id; `ANONYMOUS` sin id. Nunca se inventa un actor.
- `resource_type`: minúsculas separadas por puntos (`gobierno.politica`).
  `action`: código con al menos un punto (`m3.policies.create`).
- `outcome`: `SUCCESS`, `FAILURE` o `DENIED`.
- `safe_details` se guarda como JSON canónico. Se rechazan claves que parecen secretos
  (password, clave, secret, token, credential…), en cualquier nivel.
- La consulta exige `project_id` (no hay consultas globales) y admite filtros por actor,
  acción, tipo e id de recurso, resultado y rango `[desde, hasta)`. Orden: más reciente primero.
- **Supervisión de toda la plataforma:** la consulta devuelve los eventos del proyecto escritos
  por cualquier módulo (por ejemplo `m1.assets.register`, membresías y roles del proyecto), no solo
  los de M3. Los eventos sin proyecto (inicio de sesión, administración de plataforma) no aparecen
  aquí: los consulta el administrador con `tc.audit.administration.read`.

**Versiones**
- El estado se convierte a JSON canónico (claves ordenadas) y se calcula su SHA-256.
- Si el hash es igual al de la versión vigente, **no se crea versión** (`creada=false`) y se
  devuelve la vigente. Leer, fallar o guardar lo mismo no versiona.
- Numeración 1, 2, 3… por recurso; cada versión apunta a la anterior.
- Concurrencia: `previaEsperada` es la versión que el llamador leyó. Si ya no es la vigente,
  se lanza `ConflictoVersionException` (409). `Previa.ninguna()` espera crear la primera; `null`
  omite la comprobación.
- Exige actor identificado (`USER` o `SERVICE`) y un motivo de 1 a 500 caracteres.
- `estadoJson` devuelto es el texto que PostgreSQL conserva en `jsonb`: mismo contenido,
  formato posiblemente distinto. La comparación usa siempre `content_hash`.
- **Lectura solo de recursos de M3:** el registro de versiones es común, pero esta API autoriza
  con permisos `m3.*`. Por eso `historial`, `version` y la comparación solo publican tipos
  `gobierno.*`; cualquier otro tipo (por ejemplo `catalogo.activo`) responde 404. Las versiones
  de otro módulo se consultan por la API de su propietario, con sus permisos y alcances.

**Paginación**: `page` desde 1; `page_size` de 1 a 100 (25 sugerido). Fuera de rango se
rechaza, no se corrige. `has_next` sin total calculado.

**Inmutabilidad**: los triggers del tronco rechazan `UPDATE` y `DELETE` sobre eventos y versiones.

## Persistencia

- `V30__gobierno_auditoria_y_versionado.sql` creó `gobierno.evento_auditoria` y
  `gobierno.version_recurso` cuando M3 trabajaba sin el tronco común.
- `V63__gobierno_auditoria_unificada.sql` (numerada `V35` hasta el 3-12-2026; se renumeró para ir después de `V62` de M2, porque Flyway no admite migraciones fuera de orden):
  1. Añade `organization_id` (opcional, con clave foránea) a `auditoria.evento`, más índices
     por proyecto, empresa, recurso y actor. Los eventos y escritores anteriores siguen siendo válidos.
  2. Copia a las tablas del tronco, con los mismos identificadores, los eventos y versiones de M3
     cuyo proyecto y empresa existen. Lo que no cumpla queda solo en las tablas antiguas.
  3. Cambia las claves de `politica`, `ficha_activo`, `evaluacion_cumplimiento` y
     `relacion_linaje` para que apunten a las tablas del tronco. Se validan; si hubiera filas
     antiguas sin trasladar, la clave queda `NOT VALID` con un aviso en lugar de abortar.
  4. Cierra las tablas antiguas: un trigger rechaza cualquier inserción nueva. No se borran.

Probado en una base con historial previo de M3 (V34 → V63): eventos con su empresa, cadena de
versiones y política trasladados, y las cinco claves validadas.

## Identidad, autorización y correlación

Ver `IntegracionTroncoComun.md`:

- `IdentidadTroncoComun` toma el actor de la sesión verificada (`IdentidadActualApi`). Sin
  sesión, la respuesta es 401.
- `AutorizacionTroncoComun` evalúa cada permiso `m3.*` con `AutorizacionApi` en ámbito PROJECT.
- `CorrelacionTroncoComun` entrega el `request_id` de la operación (`CorrelacionOperacionApi`).
  Las respuestas HTTP de M3 (`RespuestasGobierno`) usan el mismo identificador del tronco.
- Los permisos se dan de alta en `V34__gobierno_permisos.sql`.

## Pendiente

1. Que identidad, contexto, cuentas, secretos y catálogo registren mediante `AuditoriaApi` y
   `VersionadoApi` en lugar de SQL directo (cambio de cada dueño). Ya escriben en la misma tabla,
   así que M3 los ve; el cambio unificaría validaciones, `organization_id` y correlación.

## Pruebas

- Unitarias (sin base de datos): representación canónica, reglas de auditoría, correlación,
  versionado sin cambios, conflictos, permisos y paginación.
- `GobiernoPostgresTests` (etiqueta `postgres`): migración real, aislamiento por proyecto,
  enlace versión–evento, inmutabilidad, registro común con el tronco (M3 ve un evento escrito por
  el catálogo), tablas antiguas cerradas y versiones solo de `gobierno.*`.
- `GobiernoSeguridadPostgresTests`: el `request_id` del evento coincide con la cabecera
  `X-Request-Id` y con `meta.request_id` de la respuesta.
