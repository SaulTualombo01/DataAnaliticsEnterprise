# M2 ↔ TC13: implementación, revisión B3 y pendientes

Responsable: Saúl, Módulo 2 (Calidad). Trabajo preparado en `codex/m2-tc13-b3` desde `origin/dev` en `3e61640`; publicación en `dev` solicitada expresamente por Saúl después de la revisión. El PR [M1/TC13 #6](https://github.com/SaulTualombo01/DataAnaliticsEnterprise/pull/6) ya estaba fusionado en `dev`; no se fusionaron las ramas antiguas.

## Dictamen del oráculo

Ratificación técnica **provisional de las fórmulas y del comportamiento esperado**, sin cambiar `b3-oraculo-1`. No equivale a aceptar la prueba conjunta Q2-16 ni a verificar los archivos originales.

| Escenario con defectos | Aprobadas / evaluadas | Métrica | Cobertura | Cumplimiento |
| --- | --- | --- | --- | --- |
| REQUIRED(correo), umbral 95 % | 18 / 20 | 90,00 % | 100,00 % | FAIL |
| UNIQUE_KEY(id_cliente), umbral 100 % | 18 / 19 | 94,74 % | 95,00 % | PARTIAL_COVERAGE |
| NUMBER_RANGE(edad, 18–99), umbral 90 % | 17 / 20 | 85,00 % | 100,00 % | FAIL |

Global: **FAIL** y **7 hallazgos**. El identificador vacío reduce el denominador de unicidad; no se debe cambiar a 18/20 ni aprobar la regla por redondeo. En limpio, las tres reglas dan 20/20, métrica y cobertura 100 %, global PASS. El valor `45.0` es válido para el rango.

Se recibió el JSON y la guía, pero **no los dos CSV**. Las pruebas añadidas generan registros sintéticos derivados de los defectos descritos y comparan todos los conteos, porcentajes, estados y hallazgos contra el JSON recibido. No reproducen los archivos originales ni afirman coincidir con sus SHA-256. La copia inalterada del oráculo está en `DataAnaliticsEnterprise/Backend/src/test/resources/calidad/oraculo_b3.json`.

### Corrección necesaria en el guion

El punto de trazabilidad de la guía pide consultar «el mismo hash de contenido» mediante `GET …/reads/{read_id}`. El DTO público `LecturasApi.Recibo` vigente **no contiene ese hash**. Un recibo live no debe confundirse con la ficha de captura, que sí contempla un hash de contenido.

Propuesta para acordar con TC13: comprobar la igualdad de `read_id`, proyecto, activo, versión de metadatos, campos, fecha de observación, representación, alcance y conteos del recibo. Comprobar los SHA-256 de los CSV originales por separado, antes de cargarlos en M1. Si el equipo exige un hash de contenido en live, debe definir primero su contrato y codificación; un hash del archivo y otro de JSON de celdas no son intercambiables. M2 no inventa un campo ni cambia el DTO de TC13.

## Qué se implementó en Calidad

1. `QualityInputCatalog` obtiene el activo y sus campos versionados exclusivamente mediante `CatalogoApi`. Comprueba proyecto, activo, organización, estado y versión; rechaza nombres duplicados y limita el alcance a los 100 campos admitidos por TC13. Conserva un perfil M2 para la regla, sin cambiar los tipos originales de M1.
2. `Tc13InputAdapter` convierte `raw_cells_v1` a la entrada del motor existente. Reutiliza la conversión numérica de `CsvParser`; conserva el texto incorrecto para que sea medido como incumplimiento.
3. `Tc13EvaluationsService` llama a `LecturasApi.leer` en modo `live` dentro del hilo autenticado de la petición. No usa HTTP entre módulos ni lleva la sesión a un worker. Congela las versiones de reglas y el perfil, limita concurrencia y carga, aplica idempotencia y vuelve a comprobar los permisos antes de publicar.
4. `QualityReportWriter` publica el informe y sus incidencias dentro de una misma transacción. Lo reutilizan las evaluaciones CSV anteriores y las nuevas de TC13.
5. Historial, detalle, resultados, panel por dimensión, eliminación de análisis y seguimiento de incidencias utilizan las tablas M2 existentes. Cada evaluación TC13 completada conserva su `read_id`; las lecturas parciales conservan el recibo y el fallo, sin informe ni incidencias.
6. La consulta explícita de evidencia de una evaluación live informa que no se conservaron las celdas. No vuelve a leer el origen actual haciéndolo pasar por evidencia histórica.
7. En la interfaz real, Calidad incorpora **Usar activo de M1**. Se introduce el UUID que aparece en Catálogo, se consultan sus metadatos y se reutilizan el formulario de reglas y el asistente de evaluación. Las incidencias distinguen «Fila TC13» de «Línea CSV». El modo demo mantiene su comportamiento sintético.
8. OpenAPI 3.1.1, JSON Schema 2020-12, ejemplo de petición y contrato empacado de Swagger documentan la variante `TC13_LIVE`, sin crear rutas paralelas.

### Invariantes de lectura

- `row_reference_kind=TC13_ROW_NUMBER`: las incidencias conservan el ordinal de datos recibido, desde 1. No se suma un encabezado. Para estos CSV del anexo, la línea física es ordinal + 1; **esa fórmula no se generaliza a CSV con celdas entrecomilladas que abarcan varias líneas**.
- `VALUE` con `raw_value=""` sigue siendo cadena vacía; REQUIRED con blancos como faltantes lo cuenta como faltante. `NULL` y `MISSING` se llevan a ausencia para el motor. `PARSE_ERROR` rechaza el contrato de entrada; no se inventa un porcentaje.
- Solo se calcula con `execution_state=COMPLETED` y `scope.complete=true`. Un parcial responde **422 INPUT_PARTIAL**, aunque el subconjunto recibido parezca limpio.
- Los resultados persistidos no incluyen celdas ni valores de clientes. El recibo, los perfiles, las versiones de reglas y las referencias de fila sirven para localizar y explicar el análisis.
- Se conserva la separación entre ejecución COMPLETED y cumplimiento PASS/FAIL/PARTIAL_COVERAGE.

## Migración y permisos que debe revisar el equipo

La migración nueva es **V68__calidad_lecturas_tc13.sql**. V64, V65, V66 y V67 permanecen intactas. Antes de publicar, coordinar que nadie haya asignado V68 en otra rama.

V68 cambia únicamente la persistencia de M2. **No amplía los permisos de ningún rol**:

- Añade origen y `read_id` a las evaluaciones M2. El recibo se referencia, nunca se modifica ni se elimina.
- Conserva una FK para las entradas CSV locales y vincula cada incidencia al mismo activo y proyecto de su evaluación, admitiendo también entradas TC13.
- **Bloqueo de integración detectado:** `CatalogoApi.consultarActivo` y `consultarCamposVersion` exigen `m1.assets.read` y `m1.dictionary.read`. La matriz vigente no se los concede a ANALISTA_CALIDAD; además, `CatalogoHttpPostgresTests.rolSinAccionYAlcanceDeHermanoNoDanAcceso` comprueba expresamente esa denegación. No se cambió esa política para hacer pasar B3. Calidad devuelve `403 CATALOG_METADATA_ACCESS_REQUIRED` sin leer contenido cuando falta acceso.
- El escenario B3 automatizado simula temporalmente la delegación de esos dos permisos **solo en su fixture aislado y los restaura al salir**. Eso valida el código consumidor, pero no demuestra que la cuenta ordinaria de Calidad esté habilitada en producción. Antes de la prueba conjunta, M1 y el tronco deben acordar un contrato de metadatos para M2, o aprobar la lectura mínima con el ajuste de matriz y pruebas que corresponda a sus responsables. No basta con conceder TC13.
- Los permisos `tc13.reads.create` y `tc13.content.read` siguen siendo concesiones explícitas ASSET. Para consultar el recibo por HTTP se necesita además `tc13.reads.receipts.read`. El único rol funcional por usuario/proyecto sigue vigente.

No se editaron clases de producción, controladores, migraciones anteriores ni componentes de los otros módulos. Se adaptaron dos pruebas compartidas de actualización para incluir V68 y comprobar las columnas M2 `origin` y `read_id`, conservando sus verificaciones de datos, auditoría y permisos. Tampoco se cambiaron versiones del stack ni se movieron carpetas.

## Cómo probar B3 con los archivos del equipo

1. Actualizar y arrancar el monolito unificado con PostgreSQL y Flyway; no limpiar la base habitual ni ejecutar `down -v`. Configurar `TIC_CATALOGO_CSV_DIRECTORY` fuera del checkout y `TIC_READS_ENABLED=true`. El almacén CSV propio de M2 sigue usando su configuración de cifrado existente.
2. Con la cuenta de **Catálogo**, subir cada CSV a M1, registrar y activar su fuente, y ejecutar el descubrimiento. Anotar `asset_id` y `metadata_version_id` de cada activo. Un CSV subido directamente en Calidad sigue siendo una entrada local; no constituye una lectura TC13.
3. **Resolver primero el bloqueo de metadatos con M1 y el tronco.** Después, con administración, incorporar la cuenta de Calidad al proyecto con rol ANALISTA_CALIDAD y alcance de proyecto. Conceder los dos permisos de contenido TC13 sobre cada ASSET; añadir recibos si se comprobarán por HTTP. No conceder un segundo rol funcional ni cambiar tablas de permisos manualmente en la base habitual como atajo.
4. Entrar con la cuenta de Calidad, seleccionar el proyecto y pulsar **Usar activo de M1**. Introducir su UUID. Crear REQUIRED(correo), UNIQUE_KEY(id_cliente) y NUMBER_RANGE(edad) con los umbrales y coberturas del anexo. REQUIRED debe considerar los blancos como faltantes.
5. Ejecutar el asistente. Revisar los resultados y el identificador de lectura en el detalle. Repetir con el segundo activo. Comparar los hallazgos usando `tc13_row_number`, no `csv_line`.
6. Para el negativo, enviar la misma petición por Swagger o un cliente HTTP autenticado, con una **nueva** `Idempotency-Key` y `max_rows=10`. Debe responder INPUT_PARTIAL. En el historial habrá un fallo trazable, sin resultados de calidad ni incidencias nuevas para esa ejecución.
7. Solo con ambos archivos originales verificados y el caso parcial probado en la sesión conjunta, dejar Q2-16 como ACEPTADO.

Petición a `POST /api/v1/projects/{project}/quality-evaluations`:

```json
{
  "input_kind": "TC13_LIVE",
  "asset_id": "UUID_DEL_ACTIVO_M1",
  "metadata_version_id": "UUID_DE_SU_VERSION",
  "rule_ids": ["UUID_REGLA_1", "UUID_REGLA_2", "UUID_REGLA_3"],
  "expected_rule_versions": {
    "UUID_REGLA_1": "UUID_VERSION_1",
    "UUID_REGLA_2": "UUID_VERSION_2",
    "UUID_REGLA_3": "UUID_VERSION_3"
  },
  "max_rows": 10000,
  "max_bytes": 10485760,
  "timeout_ms": 20000
}
```

Los UUID de este bloque son marcadores, no valores válidos. La sesión usa cookie y cabecera CSRF del tronco; la identidad no se envía en el JSON. El servidor obtiene los UUID de campos desde el catálogo. La respuesta 202 puede traer ya el estado final porque la lectura live se ejecuta de manera acotada en la petición; el flujo CSV mantiene su cola anterior.

## Estado del código y pendientes de M2

| Área | Estado actual | Qué falta y por qué |
| --- | --- | --- |
| CSV propio de M2 | Carga, deduplicación, cifrado, tipos, retención de 30 días, reglas y evaluaciones persistidas | Mantener su diferenciación respecto a los archivos M1. No migrar ni borrar los datos existentes como parte de B3. |
| Motor | Seis dimensiones, reglas versionadas, cálculo decimal, cobertura y estados separados, hallazgos por campo/fila | Las pruebas B3 no certifican toda la calidad de un activo ni sustituyen pruebas de cada fuente real. |
| Integración B3 live | Consumidor implementado por interfaces públicas, con persistencia del recibo, informe e incidencias; prueba aislada con delegación simulada | **Bloqueante:** acordar el acceso de Calidad a metadatos M1 sin contradecir su matriz. Después recibir los dos CSV originales, verificar sus hashes y realizar el acta conjunta. |
| Reglas live con referencias | Rechazadas explícitamente al evaluar; ocultas en el formulario live | Definir lecturas TC13 adicionales, versiones, completitud y trazabilidad de las referencias antes de habilitar FOREIGN_KEY/REFERENCE_EQUALS. El soporte local existente no se elimina. |
| Capturas TC13 A7 | No implementadas en M2; el proveedor actual no habilita `mode=capture` | Ratificar contrato y A8 con el equipo; después agregar consumo de captura, expiración 410 y acceso a evidencia autorizado. No crear otro esquema ni programar el cifrado de TC13 desde M2. |
| Retención | CSV propios M2: 30 días. Live: no se conserva contenido. Recibos: inmutables en TC13 | Los 7 días propuestos corresponden a capturas TC13, no reemplazan los 30 días locales. Acordar cómo representará M2 su expiración al integrarlas. |
| Hash en recibos live | No existe en el DTO público actual | Corregir el punto del guion o ampliar el contrato de TC13 mediante acuerdo; no afirmar una comparación imposible. |
| Experiencia de selección M1 | Conexión explícita por UUID dentro de Calidad | Posterior mejora: seleccionar un activo desde Catálogo o un selector común, coordinada con su responsable. No se cambió su navegación compartida en esta tarea. |
| Entrega | PR #9 en borrador hacia dev; regresión backend completa aprobada localmente | Esperar la verificación remota del nuevo commit. Las pruebas compartidas ya comprueban V68. El bloqueo funcional de metadatos M1 y la aceptación conjunta siguen pendientes; un CI verde no los resuelve. |

## Respuesta sugerida para David y el equipo

> Desde M2 ratifico provisionalmente las fórmulas y expectativas de `b3-oraculo-1`: limpio PASS; defectos FAIL, con REQUIRED 18/20, UNIQUE_KEY 18/19 y cobertura 95 %, NUMBER_RANGE 17/20, y siete hallazgos. El adaptador conserva los ordinales TC13, los VALUE vacíos y la conversión numérica sin descartar valores defectuosos; rechaza los parciales como INPUT_PARTIAL y guarda read_id. La prueba automatizada con datos derivados y delegación de metadatos simulada coincide, pero necesito los dos CSV originales para verificar sus SHA-256 y cerrar la aceptación conjunta. Hay un bloqueo de contrato: los métodos públicos M1 exigen permisos que su matriz niega a Calidad. Necesitamos acordar un acceso de metadatos para M2; mantuve la denegación actual. Propongo además corregir el punto del hash de la guía: el recibo live público no lo expone; podemos comparar su identidad y metadatos inmutables y verificar el hash del archivo por separado. M2 prepara V68 sin tocar V64–V67 ni ampliar permisos. Las capturas de siete días y su cifrado quedan pendientes del acuerdo A7/A8 y del proveedor TC13. Se actualizaron las expectativas compartidas a V68 y la regresión backend completa pasa con 541 pruebas.

La convocatoria indica 18/12/2026, fecha anterior al reloj del entorno durante esta revisión. Saúl debe confirmar la nueva fecha y hora; no se confirmó ni se envió disponibilidad en su nombre.

## Verificación realizada y límites de la entrega

- **M2: 56 pruebas backend aprobadas**, incluidas PostgreSQL 18, migración V68, B3 por HTTP con TC13 real y delegación de metadatos solo de prueba, rechazo del parcial, idempotencia, revocación, evidencia live no disponible, eliminación del análisis sin borrar el recibo y denegación normal de metadatos M1.
- **Frontend: 91 pruebas aprobadas**, incluidas tres nuevas que verifican la consulta explícita de un activo M1 y la petición live del asistente.
- **Playwright: 14 recorridos del frontend aprobados**, con un worker. Además, **2 recorridos reales de Calidad sobre PostgreSQL aprobados** para persistencia, acumulación de dimensiones y tipos de CSV anteriores. Estos dos recorridos reales siguen probando el flujo CSV local; no se presentan como una sesión B3 con los archivos originales.
- Compilación real del frontend, empaquetado backend y Spotless aprobados. ESLint: cero errores y 12 advertencias existentes; el empaquetado avisa de un fragmento compartido de algo más de 500 kB.
- OpenAPI autocontenido, copia de Swagger y JSON Schema M2 validados: 19 operaciones y 5 ejemplos, incluido TC13_LIVE.
- **Regresión completa del monolito: 541 pruebas backend aprobadas, sin fallos, errores ni pruebas omitidas.** Se corrigieron las seis aserciones desactualizadas por V68: versión final 68 y cuatro migraciones desde V64 (V65–V68). Las pruebas siguen comprobando integridad de datos, auditoría, ausencia de concesiones TC13 implícitas, idempotencia de migración y las nuevas columnas M2. En Windows se usó una ruta temporal canónica para que las seis pruebas del almacén CSV también pasaran, sin modificar su código. La matriz de permisos original permanece intacta.
- Se intentó actualizar Graphify; la herramienta no está instalada y no había grafo local. No se generó un índice ficticio.

No se verificaron los SHA-256 de los CSV originales, una captura TC13, su expiración 410 ni el cierre de Q2-16. No se modificó la base de trabajo del usuario: las pruebas crearon y eliminaron sus propios contenedores y bases temporales.
