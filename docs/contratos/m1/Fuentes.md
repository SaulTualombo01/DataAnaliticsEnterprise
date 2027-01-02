# M1-05 — Gestión de fuentes PostgreSQL, MySQL, CSV y JSON

Contrato 1.3.0, 2 de enero de 2027. Base técnica 1.2.0 del 21 de noviembre de 2026;
M1-07 agregó CSV, M1-09 MySQL y M1-10 JSON.
M1-06 añade sslmode opcional;
el valor omitido conserva verify-full y las solicitudes anteriores siguen siendo válidas. Contratos adyacentes:
fuentes.openapi.json, fuentes.schema.json y fuentes.examples.json.
Complementa el contrato de consultas de activos/campos1.0.0, que no cambia.

## Operaciones y permisos

La fachada Java es org.dataanaliticsent.Catalogo.FuentesApi. El actor siempre
proviene de IdentidadActualApi; el cliente no puede elegir actor, organización,
ID nuevo, estado inicial, revisión inicial ni referencia de credenciales.

| Método y ruta, bajo /api/v1/projects/{project_id} | Permiso | Resultado |
| --- | --- | --- |
| POST /sources | m1.sources.create | 201 y Location; nueva fuente disabled, revisión0 |
| GET /sources | m1.sources.read | Lista paginada sin configuración |
| GET /sources/{source_id} | m1.sources.read | Detalle y configuración no secreta |
| PUT /sources/{source_id} | m1.sources.update | Edita nombre/configuración con revisión esperada |
| POST /sources/{source_id}/activations | m1.sources.enable | Cambia a enabled |
| POST /sources/{source_id}/deactivations | m1.sources.disable | Cambia a disabled |
| POST /sources/{source_id}/retirements | m1.sources.retire | Retiro lógico terminal |

Todas exigen sesión TICSESSION. Las escrituras exigen CSRF y application/json.
Usar el flujo de autenticación compartido: obtener CSRF, iniciar sesión con el
mismo almacén de cookies y solicitar de nuevo CSRF antes de escribir.

GESTOR_CATALOGO dispone inicialmente de estos permisos dentro de sus proyectos.
Administrar la empresa o el sistema no concede acceso funcional automáticamente.
Registrar una fuente exige alcance PROJECT; SOURCE solo permite operar sobre
las fuentes concedidas. ASSET no asciende a fuente. El filtrado ocurre en SQL
antes de paginar, sin contar ni mostrar fuentes fuera del alcance.

## Solicitudes

Alta de ejemplo, sin conectarse al origen:

```json
{
  "name": "Ventas",
  "type": "postgresql",
  "configuration": {
    "host": "db.example.test",
    "port": "5432",
    "database": "empresa"
  },
  "reason": "Registrar origen autorizado"
}
```

El alta admite PostgreSQL, MySQL, CSV y JSON. CSV requiere carga previa mediante [Csv.md](Csv.md)
y configuración exacta file_ref/encoding/delimiter del mismo proyecto.
JSON requiere carga previa mediante [Json.md](Json.md) y configuración exacta
file_ref/records_pointer, igual a la del archivo cargado. MySQL usa la configuración
de PostgreSQL ([ConexionMysql.md](ConexionMysql.md)). REST conserva su planificación posterior. Los DTO de
lectura admiten los tipos del modelo existente para futuras incorporaciones.

PUT requiere name, configuration, expected_revision y reason; reemplaza nombre
y configuración completos. El tipo, proyecto, creador e identidad son inmutables.
Las transiciones requieren únicamente expected_revision y reason:

```json
{"expected_revision": 0, "reason": "Habilitar la fuente"}
```

El puerto se envía como texto decimal entre1 y65535. Host admite nombre/IP,
incluido IPv6 válido; no admite URL, usuario, ruta, parámetros o fragmento.
No se realiza resolución DNS ni conexión durante el registro. Nombre y motivo
son obligatorios, acotados y sin caracteres de control.

El cuerpo JSON es un objeto de hasta16384bytes, con campos exactos. Se rechazan
campos duplicados/desconocidos, valores numéricos donde se exige texto, revisiones
decimales/fuera de rango, valores nulos y contenido adicional después del objeto.
Se rechazan password, token, actor_id, credential_ref o equivalentes fuera de
los campos admitidos; tampoco se aceptan secretos dentro de configuration.
Estas rutas de metadatos no guardan ni devuelven credenciales. M1-06 incorpora
una entrada separada y protegida: [ConexionPostgres.md](ConexionPostgres.md).

## Ciclo de vida y concurrencia

La fuente nace disabled y sin credential_ref. Enabled indica habilitación lógica;
no certifica conexión, credenciales ni descubrimiento. M1-06 ya prueba conexión y vincula
SecretosApi; sin referencia cifrada activa, el conector falla cerrado.

El cambio de destino solo se admite estando disabled, sin credenciales vinculadas,
sin activos y sin descubrimientos previos. Para otro origen ya utilizado se debe
registrar otra fuente; así no se reasignan silenciosamente los activos anteriores.
Renombrar con la misma configuración sigue permitido antes del retiro.

Retired es terminal: conserva fuente, activos, versiones y referencias; no hay
borrado físico ni reactivación. Una fuente deshabilitada/retirada mantiene lectura
autorizada de sus metadatos. Un proyecto archivado permite lectura histórica y
prohíbe estas escrituras. Cuenta/empresa/membresía/rol revocados retiran acceso.

Cada modificación real incrementa revision. Una revisión obsoleta produce409.
Repetir el mismo nombre/configuración o estado con la revisión actual es una
operación sin cambios: no incrementa revisión ni duplica auditoría. Una repetición
con revisión anterior sigue generando conflicto; no hay clave de idempotencia de alta.

## Respuestas y errores

Las mutaciones devuelven un recibo con id, project_id, status, revision y updated_at;
no devuelven configuración existente ni credenciales. El detalle exige su permiso
de lectura separado. Las respuestas usan data/meta.request_id y Cache-Control:no-store.

GET /sources admite page, page_size (máximo100), status y q. Orden estable por
created_at,id. q es una búsqueda literal de nombre; % y _ no actúan como comodines.
page_info contiene returned_count y has_next, sin un total global fuera del alcance.

| HTTP/código | Significado |
| --- | --- |
| 401 AUTHENTICATION_REQUIRED | Falta identidad vigente |
| 403 ACCESS_DENIED / CSRF_INVALID | Falta permiso o protección CSRF |
| 404 RESOURCE_NOT_FOUND | Fuente/contexto/alcance no disponible; no revela pertenencia ajena |
| 409 SOURCE_REVISION_CONFLICT | Revisión obsoleta |
| 409 SOURCE_STATE_CONFLICT | Fuente retirada |
| 409 SOURCE_DESTINATION_LOCKED | Cambio de destino incompatible con estado/uso/credenciales |
| 413 REQUEST_TOO_LARGE | Cuerpo superior a16KiB |
| 415 UNSUPPORTED_MEDIA_TYPE | No se envió application/json |
| 422 VALIDATION_ERROR | Solicitud o parámetros inválidos |
| 503 SOURCES_UNAVAILABLE | Persistencia/auditoría no disponible |

Errores seguros en Problem Details, con request_id correlacionado, sin valores
de entrada, configuración de conexión, SQL ni secretos en el mensaje.

## Persistencia y auditoría

Se reutiliza catalogo.fuente y sus índices/revisión existentes; no hay migraciones
nuevas ni cambios en las históricas V2/V4. Las escrituras del caso de uso y su
auditoría comparten transacción. Un fallo de auditoría revierte ambos cambios.
Se registran actor, recurso, proyecto, acción, tiempo, request_id, motivo y revisión/
estado resultantes. No se copia configuración o referencia de credencial al evento.
La revisión de fuente controla concurrencia; no se declara un snapshot completo
de cada configuración. Las versiones de activos continúan en su mecanismo existente.

Las escrituras coordinan el bloqueo administrativo transaccional937245813 con TC,
vuelven a evaluar el permiso después de adquirirlo y bloquean la fila de fuente.
El CAS de revisión protege contra modificaciones simultáneas. Es la estrategia
conservadora del volumen inicial; no protege escrituras SQL externas arbitrarias
ni promete escalabilidad ilimitada. No se consulta ningún origen en estas operaciones.

## Verificación y siguientes entregas

Desde la raíz de M1, con JDK24 y PostgreSQL18 local:

```powershell
python tools/verificar_postgres.py
python tools/validar_contratos.py
```

Regresión final:273 pruebas conjuntas, cero fallos/errores/omisiones; incluye15
nuevas pruebas HTTP/SQL de fuentes. JAR arranca correctamente y se validaron105
respuestas de fuentes contra Schema, además de40 respuestas de activos/campos.
Se prueban permisos, alcances antes de paginar, CSRF, tipos/cuerpos JSON,
concurrencia, credenciales protegidas, retiro/historial, archivo y rollback de auditoría.
Las bases/JAR de prueba son temporales y se detienen al terminar.

Esta entrega es backend/API. Las pantallas de gestión de fuentes corresponden
a M1-08. La interfaz compartida TC ya existente mantiene su funcionamiento.
M1-06 ya incorpora conexión PostgreSQL y el proveedor real de SecretosApi.
Las pantallas están implementadas en [InterfazFuentes.md](InterfazFuentes.md).
El cierre integrado conserva la dependencia de lectura real TC13 (TC-12).
