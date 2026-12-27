# M1-07 — Archivos CSV y catálogo inferido

21 de noviembre de 2026. Contrato CSV 1.0.0 en csv.openapi.json, csv.schema.json
y csv.examples.json. Fuentes pasa a 1.2.0: agrega CSV al alta sin retirar PostgreSQL.
Las lecturas de catálogo y conexión PostgreSQL conservan 1.0.0.

## Responsabilidad y almacenamiento

M1 recibe un archivo de origen completo y conserva su copia local inmutable y un
manifiesto PostgreSQL por proyecto. La copia es el origen estable de esa fuente CSV;
no constituye una captura TC13, una versión de contenido ni una réplica de una BD.
El catálogo, sus versiones y sus respuestas guardan estructura, no filas empresariales.
TC13 sigue como contrato/mock: no se agregan rutas de lectura ni descarga de celdas.

El repositorio usa el puerto interno AlmacenCsv y un adaptador de archivos local.
Es una capacidad M1 inicial; no se presenta como servicio general de archivos del
tronco común ni se obliga a otros módulos a depender de implementaciones internas.
Una futura infraestructura compartida puede sustituir el adaptador conservando su puerto.

El backend arranca con almacenamiento CSV deshabilitado. El operador crea un
directorio absoluto, privado y fuera del checkout, frontend y contenido estático,
y configura TIC_CATALOGO_CSV_DIRECTORY. No se aceptan nombres/rutas/URLs de cliente.
Solo se usan UUID generados por el servidor y extensión .csv; se rechazan enlaces
simbólicos de raíz/archivo y una raíz distinta de su ruta real.

Ejemplo de configuración Java Properties para un directorio ya creado:

```properties
TIC_CATALOGO_CSV_DIRECTORY=C:/TIC-local/catalogo-csv
```

No se modifica automáticamente el .env del usuario ni se crea ese directorio.
El acceso del SO debe limitarse al usuario del backend/operador. Este adaptador no
implementa cifrado de contenido en reposo; usar disco/volumen protegido según el
entorno. En Docker, suministrar configuración y montar un volumen privado persistente;
el Compose actual no añade este volumen. La entrega no reconstruye imágenes.

La primera versión está orientada a una instancia. Varias instancias necesitan
el mismo almacenamiento durable y coordinación de capacidad. Respaldo/restauración
debe incluir base, archivos y correspondencia SHA-256. No hay borrado automático,
vencimiento ni descarga pública. Los archivos registrados permanecen al retirar
la fuente para conservar historia; la gestión de retención requiere otro incremento.

## Flujo y permisos

1. POST /api/v1/projects/{project_id}/csv-files?delimiter=,
   con cuerpo text/csv UTF-8. Se devuelve HTTP 201 con id, hash, tamaño y alcance
   de inferencia; no se devuelve nombre de archivo, ruta o muestra de valores.
2. POST /api/v1/projects/{project_id}/sources, con type:csv y configuración exacta:
   file_ref del recibo, encoding:utf-8 y delimiter coincidente. La referencia debe
   estar registrada en ese proyecto. Alta deshabilitada/revisión cero, sin credenciales.
3. Habilitar mediante el endpoint de fuentes con expected_revision y reason.
4. POST /api/v1/projects/{project_id}/sources/{source_id}/csv-discoveries,
   JSON exacto de hasta 4 KiB: {"expected_revision":1}.
5. Consultar activo y campos usando la API de catálogo existente. /fields exige
   metadata_version_id, también para CSV.

La carga y el alta exigen m1.sources.create con alcance PROJECT; un alcance SOURCE
o ASSET no asciende. Descubrir exige m1.discovery.execute sobre la fuente.
Sesión TICSESSION y CSRF obligatorios; administradores no heredan permisos funcionales.
La autorización se comprueba antes de leer y otra vez al publicar, bajo bloqueo
administrativo compartido. Cambios de fuente o revocaciones durante I/O descartan
la publicación. Proyectos archivados permiten las lecturas históricas de catálogo
autorizadas, pero impiden cargas y nuevos descubrimientos.

El cliente no elige actor, referencia criptográfica, SQL, URL o ubicación física.
No se usan credenciales TC-11 en CSV. No se agrega ningún permiso o concesión al RBAC.

## Perfil y límites iniciales

- Hasta 10 MiB por archivo, 100 archivos y 100 MiB registrados por proyecto.
  Dos operaciones de archivo simultáneas por instancia; saturación se rechaza sin cola.
  El límite de cuota se comprueba en transacción bajo el bloqueo administrativo.
- UTF-8 estricto, BOM inicial opcional. Todo el contenido se recorre para verificar
  UTF-8, NUL e integridad; la gramática y los anchos se validan en la muestra.
  Solo CSV sin compresión; sin multipart ni detección automática de delimitador.
- Delimitador explícito: coma, punto y coma, tabulación o barra vertical.
  Cabecera obligatoria, 1..256 columnas, nombres no vacíos de hasta 200 caracteres,
  sin controles y únicos tras normalización NFC; se conserva el caso y espacios.
- Comillas dobles, comillas escapadas y saltos dentro de celdas admitidos. No se
  omiten filas vacías, reparan anchos ni ignoran errores de la muestra.
- Se infieren hasta 1.000 filas, con una fila adicional de lookahead. El parser
  tiene un presupuesto de 2 Mi caracteres y campos de muestra de hasta 16.384
  caracteres; excederlo rechaza la operación sin publicar resultados parciales.
  Se copia/recorre con buffers, sin cargar el archivo completo ni conservar muestras.
  Los límites son decisiones iniciales del prototipo, no mediciones de un SLA.

Se usa Apache Commons CSV 1.14.1 (versión estable fijada, no SNAPSHOT), con perfil
RFC4180 estricto y delimitador configurado. Referencias oficiales:
[historial de versiones](https://commons.apache.org/proper/commons-csv/changes.html)
y [configuración del parser](https://commons.apache.org/proper/commons-csv/apidocs/org/apache/commons/csv/CSVFormat.Builder.html).

La biblioteca no limita por sí sola el tamaño de una celda: el lector acotado
limita la memoria del parseo de muestra; el tamaño del archivo también está limitado.
La transferencia HTTP depende del timeout del servidor/proxy; el límite de bytes
y los dos slots no constituyen un timeout duro para clientes que no envían datos.

## Semántica de inferencia y publicación

Tipos: integer conservador (rango de 64 bits y sin ceros iniciales), number decimal/
exponente, true/false como boolean, fecha ISO y fecha-hora ISO con zona; el resto string.
Integer+number se combina como number; otros tipos distintos se vuelven mixed.
Celda vacía aporta evidencia de nulabilidad, sin convertir el literal null en nulo.
No se recortan/transforman valores. Fórmulas se tratan como texto, nunca se ejecutan.
Solo cabecera es un dataset vacío válido con tipos unknown y nulabilidad desconocida.

nullable:true significa vacío observado. nullable:false solo se usa si se recorrió
la totalidad para inferencia y hay filas sin vacíos en esa columna; en una muestra
truncada sin vacíos es null. sample_complete:false advierte que los tipos no
certifican las filas restantes. No se calculan métricas de calidad ni se eliminan anomalías.

La publicación crea un CSV_DATASET de origen INFERRED, campos, versión de estructura,
auditoría y recibo COMPLETED en una transacción corta, después de cerrar el archivo.
scope_complete del recibo se refiere al único dataset del archivo; sample_complete
describe cobertura de filas de la inferencia. Son conceptos distintos.
El recibo HTTP 201 incluye execution_id, asset_id y metadata_version_id.

Repetir sobre la misma fuente/archivo conserva IDs y versión y crea un nuevo recibo
UNCHANGED. No se fabrican versiones nuevas ni se duplican campos. Si el modelo
existente ya difiere, se rechaza STRUCTURE_CONFLICT: la reconciliación de cambios
estructurales queda para el incremento de versionado, no se sobrescribe historia.
Una fuente con activos no puede cambiar de archivo; registrar otra fuente para
otro origen. Deshabilitar o retirar no borra catálogo ni archivo.

## Integridad, fallos y operación

El manifiesto de V9 contiene id/proyecto/actor/tamaño/hash/perfil/alcance y es inmutable.
Los 12 SQL históricos se preservan. La nueva migración solo añade esa tabla, índices
y trigger. No se aplica a bases reales durante esta entrega ni se usa Flyway repair.

El archivo se crea con CREATE_NEW, se cierra y valida antes de registrar su manifiesto.
Un fallo normal de parser, cuota, autorización o auditoría elimina únicamente el
archivo no registrado de esa operación. No se publican activos/versiones parciales.
No hay transacción atómica entre filesystem y PostgreSQL: una caída abrupta entre
la copia y el commit puede dejar un archivo huérfano. Ante un commit incierto, se
consulta el manifiesto antes de borrar: si la base no puede confirmar su ausencia,
se conserva el archivo y se registra una advertencia con su UUID. Un fallo de
limpieza también requiere conciliación. La conciliación de huérfanos
exige revisar contra manifiestos y operaciones en curso; no hay limpieza automática
ni se borran archivos referenciados para corregir errores.

Antes de descubrir se comprueba tamaño, SHA-256 y formato del archivo inmutable.
El directorio está bajo control del operador: no se promete aislamiento frente a
un administrador del SO que reescriba archivos durante una lectura.
La aplicación nunca publica rutas, celdas, causas del parser ni mensajes SQL.
Auditoría solo recibe referencias y conteos. Una cabecera es metadato y sí aparece
en el catálogo/versiones; el usuario debe evitar secretos en nombres o motivos.

Errores: CSV_INVALID/CSV_SAMPLE_LIMIT 422; CSV_TOO_LARGE 413; CSV_FORMAT 415;
referencia ausente/oculta 404; estado/revisión/cuota/conflicto estructural 409;
repositorio/integridad/saturación 503; sesión 401, permiso/CSRF 403.
Cache-Control:no-store y request_id mantienen las convenciones compartidas.

Verificar con tools/verificar_postgres.py (JDK24), tools/validar_contratos.py y las
pruebas InferidorCsvTests/AlmacenCsvLocalTests. El verificador configura archivos
y PostgreSQL temporales propios; no usa datos empresariales ni el directorio real.

Actualización M1-08: pantallas de fuentes, conexión y CSV implementadas sobre el
frontend compartido; véase [InterfazFuentes.md](InterfazFuentes.md).
TC13 real conserva su planificación/dependencias y requiere autorización de contenido,
retención y coordinación de consumidores antes de declarar lectura empresarial integrada.
