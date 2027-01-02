# Descubrimiento PostgreSQL — M1-03

`DescubrimientoPostgresApi.descubrir(Solicitud)` recibe projectId, sourceId y una
lista explícita de esquemas. Descubre sus tablas ordinarias/particionadas visibles,
columnas y claves PK/UNIQUE/FK declaradas. La operación es Java, síncrona y local
al monolito. No se añaden endpoints HTTP, cola de trabajos ni motor de calidad.

El actor procede de IdentidadActualApi. Se exige m1.discovery.execute sobre la
fuente antes de leer su configuración y otra vez después de consultar el origen,
antes de publicar. No se conserva una concesión antigua durante una lectura larga.
La cuenta debe conservar permisos y contexto; no existe acceso universal administrativo.

## Alcance y lectura

Solo se consultan pg_namespace, pg_class, pg_attribute, pg_type y pg_constraint.
No se ejecutan consultas a filas empresariales, ni muestras, limpieza o inferencia
a partir de valores. La conexión es de solo lectura y usa una transacción
REPEATABLE READ. Los nombres de esquema se enlazan como parámetros SQL.

La cuenta de origen necesita CONNECT, USAGE del esquema y SELECT o REFERENCES
sobre las tablas. El fixture valida el recorrido con REFERENCES y sin SELECT
sobre filas. Solo se enumeran las tablas accesibles para esa cuenta, no se afirma
haber catalogado todas las tablas de la base. Un esquema inaccesible o inexistente
interrumpe el lote; un esquema accesible vacío registra una observación sin activos.

Se conserva namespace/nombre exactos, tipo nativo, posición, nulabilidad y
procedencia declarada. Los miembros de claves conservan el orden de conkey/confkey,
incluidas claves compuestas. Las columnas eliminadas se omiten. Un tipo sin
equivalencia segura queda UNKNOWN; JSON/JSONB no se supone objeto sin analizar datos.

Las FK hacia activos del mismo lote quedan RESOLVED, incluidas autorreferencias
y ciclos. Una referencia visible fuera del lote queda UNRESOLVED. Si la cuenta
no tiene acceso al destino queda NOT_ACCESSIBLE, sin nombres de sus columnas.
El localizador conserva la referencia declarada en la FK de origen; no concede
permiso para consultar ese destino. Los nombres con puntos/comillas se preservan
en un localizador estructurado, sin concatenarlos como SQL o interpretar su contenido.

## Acceso protegido — actualización M1-06

Desde el20/11/2026 el descubrimiento usa AccesoFuentesProtegido y la API pública
SecretosApi de TC-11 con el proveedor real de M1. Se retiró el adaptador provisional
AccesoPostgresConfigurado. Los alias TIC_SOURCE_* no se consultan en producción;
las referencias anteriores requieren ingreso explícito de material y vinculación
cifrada, sin migración automática. Ver [ConexionPostgres.md](m1/ConexionPostgres.md).

El operador autoriza destinos exactos y mantiene las claves/CA. TLS verify-full
es el valor predeterminado; disable queda exclusivamente en laboratorio local
con opt-in. No se usa la cuenta DB_USER/DB_PASSWORD de la plataforma como credencial
del origen. No hay fallback a una clave o contraseña anterior.

El conector cierra la conexión antes de finalizar la resolución TC-11, revalida
fuente/permiso/referencia y mantiene las llamadas externas fuera de transacciones
SQL de plataforma. Los queries de metadatos y el contrato Java de descubrimiento
se conservan. La cuota de conexión/login se limita por separado del presupuesto
de consultas de60s descrito abajo; no se promete un timeout total que incluya DNS.

## Límites y publicación

Valores técnicos iniciales configurables mediante tic.catalogo.discovery:

| Propiedad | Valor inicial |
| --- | --- |
| max-schemas / max-tables | 10 / 50 |
| max-columns por tabla / max-key-members por tabla | 2000 / 4000 |
| connect-timeout-seconds / socket-timeout-seconds | 5 / 15 |
| query-timeout-seconds / total-timeout-seconds | 10 / 60 |

El presupuesto total se comprueba entre consultas; cada consulta tiene timeout y
las operaciones de conexión/socket usan límites del driver. No constituye una
garantía de tiempo real exacto ni los umbrales RNF aprobados. Exceder un límite
interrumpe la operación y no publica una captura parcial como completa.

Primero termina y se cierra la lectura del origen. Después una transacción corta
de plataforma revalida el permiso, bloquea y compara la fuente con su
configuración/revisión original y publica el lote. Se insertan todos los activos/campos antes de
las relaciones, para conservar las FK de catálogo sin desactivarlas. Se guardan
versiones iniciales que incluyen restricciones y auditoría correlacionada. La
observación de fuente incluye esquemas, número de tablas y metadata_only, sin secretos.

La representación histórica v1 añade una colección opcional de restricciones;
las representaciones antiguas sin ella se leen como lista vacía. No se cambian
migraciones ni checksums. CatalogoApi.listarRestricciones usa m1.dictionary.read
y devuelve DTO públicos con miembros ordenados y estado de resolución.

Si la fuente cambia, se deshabilita o se revoca el permiso antes de publicar,
la publicación se rechaza.

## Redescubrimiento sin duplicar (M1-11)

Volver a descubrir una fuente, PostgreSQL o MySQL, reconcilia el resultado con el
catálogo vigente en la misma transacción de publicación. No hay migración nueva:
se usan el estado `missing` y las tablas de ejecución y resultado de V64.

- **Identidad estable.** Un activo se reconoce por su fuente, esquema y nombre.
  Un campo se reconoce por su ruta dentro del activo, y una restricción por su
  definición completa. Los IDs ya catalogados se conservan, así que las
  concesiones por ASSET, los recibos TC13 y las etiquetas siguen siendo válidos.
- **Contenido manual.** Las descripciones, los sinónimos y las etiquetas del
  activo y de sus campos nunca se sobrescriben.
- **Versiones.** Solo un cambio técnico crea una versión nueva: nombre, tipos,
  nulabilidad, posición, columnas nuevas o ausentes, restricciones o estado. La
  versión nueva es la siguiente de la cadena, enlaza la anterior y queda
  auditada como `m1.assets.rediscover`, con `revision`+1. Si no hay cambios, el
  resultado es `UNCHANGED` y solo se actualiza `last_discovery_at`.
- **Ausencias.** Una columna que desaparece queda en `missing` y conserva su ID.
  Un activo activo del alcance pedido (los esquemas de la solicitud, o la base
  en MySQL) que el origen ya no devuelve pasa a `missing`. Recibe una versión
  nueva y el evento `m1.assets.missing`, y aparece en `missing_tables`. Nada se
  borra. Si reaparece, recupera su mismo ID como `CHANGED`.
- **Activos retirados.** No se reactivan.
- **Alcance parcial.** Los activos de esquemas fuera de la solicitud no se tocan.
  Un fallo o un límite excedido no publica nada, de modo que nunca se infiere una
  desaparición a partir de un resultado parcial.
- **Seguimiento.** Cada publicación crea una `ejecucion_descubrimiento` en estado
  COMPLETED y un `resultado_descubrimiento_activo` por activo, con su resultado,
  la versión anterior y la nueva. El evento `m1.discovery.complete` añade
  `execution_id` y los conteos por resultado.
- **Renombrados.** No se detectan. Un renombrado aparece como un activo ausente
  más uno nuevo, que el responsable debe revisar.

## Resultado y errores

Resultado contiene correlación, fuente/proyecto, instante, `execution_id`,
recibos de tablas con IDs, versión vigente, conteos de columnas activas y
restricciones, y `outcome` (CREATED, CHANGED o UNCHANGED), más `missing_tables`. Los detalles se consultan
mediante CatalogoApi con sus permisos propios. La fecha es la de publicación de
la observación; no hay lectura de filas ni fecha de extracción de contenido.

DescubrimientoFallidoException expone únicamente CONFIGURACION_ORIGEN,
ORIGEN_NO_DISPONIBLE, ALCANCE_NO_ACCESIBLE o LIMITE_EXCEDIDO. No propaga mensajes
ni causas SQL del origen. Los errores de permiso y conflictos de publicación
conservan los tipos ya documentados. No hay estados HTTP nuevos por este contrato Java.

## Verificación reproducible

Desde la raíz, con Python, JDK24, Maven y los binarios PostgreSQL18 disponibles:

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-24"
python .\tools\verificar_postgres.py
```

PG_BIN y MAVEN_CMD permiten indicar otras ubicaciones. El script crea un clúster
temporal, dos bases separadas (plataforma/origen), contraseñas aleatorias y un
lector sin SELECT empresarial. Ejecuta clean verify con postgres-it y comprueba
el JAR. Detiene los procesos al finalizar y conserva evidencia en la carpeta
temporal indicada. No se conecta al servicio PostgreSQL instalado ni a sus bases.
TIC_TEST_ARTIFACTS permite elegir el directorio padre de esa evidencia.

Las pruebas contemplan claves compuestas/cíclicas, referencias fuera de alcance,
identificadores citados, tipos desconocidos, límites, credenciales incorrectas,
destino alterado, revocación y cambios de configuración durante la lectura, esquema
vacío y rollback del lote. El fixture SQL es exclusivo de ese origen temporal.

Referencias primarias: [catálogo pg_constraint](https://www.postgresql.org/docs/18/catalog-pg-constraint.html),
[pg_attribute](https://www.postgresql.org/docs/18/catalog-pg-attribute.html) y
[conexiones y propiedades pgJDBC](https://jdbc.postgresql.org/documentation/use/).
