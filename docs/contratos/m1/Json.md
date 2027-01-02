# M1-10: archivos JSON y estructuras admitidas

2 de enero de 2027. Contrato JSON 1.0.0 en json.openapi.json, json.schema.json y
json.examples.json. Fuentes pasa a 1.3.0. Requisitos RF1.2, RF2.2 y RNF2.

M1 recibe un documento JSON, conserva una copia inmutable como origen y cataloga sus
rutas y tipos. El catálogo, sus versiones, la auditoría y las respuestas guardan
estructura, nunca valores. La lectura de contenido JSON por TC13 no forma parte de
esta entrega: TC13 responde que el conector no está soportado.

## Flujo y permisos

1. `POST /api/v1/projects/{project_id}/json-files?records_pointer=/pedidos`, con cuerpo
   `application/json`. Permiso `m1.sources.create` con alcance PROJECT.
2. `POST /api/v1/projects/{project_id}/sources` con `type: "json"` y configuración exacta
   `file_ref` y `records_pointer`. La ruta debe ser la misma con la que se cargó el archivo.
3. Habilitar la fuente.
4. `POST /api/v1/projects/{project_id}/sources/{source_id}/json-discoveries` con
   `{"expected_revision": n}`. Permiso `m1.discovery.execute` sobre la fuente.
5. Consultar el activo `json_collection` y sus campos con la API de catálogo.

Sesión, CSRF, reautorización al publicar, revisión esperada y proyectos archivados
siguen las mismas reglas que [Csv.md](Csv.md).

## Ruta de la colección

`records_pointer` es un JSON Pointer (RFC 6901) de hasta 500 caracteres. Vacío significa
el documento completo. Solo recorre claves de objetos, no posiciones de un arreglo.

El destino puede ser un arreglo de objetos, donde cada objeto es un registro, o un solo
objeto, que se trata como un único registro.

## Resultado por caso

| Caso | Resultado |
| --- | --- |
| Objeto anidado | Campo `object` y un campo por cada clave: `/cliente`, `/cliente/nombre` |
| Arreglo de objetos | Campo `array` y los campos de sus elementos con `*`: `/items`, `/items/*/sku` |
| Arreglo de escalares | Un campo `array`; el tipo de los elementos va en `native_type`: `json:array<string>` |
| Arreglo dentro de arreglo | Un campo `array`: `json:array<array<number>>` |
| Arreglo siempre vacío | `array`, `json:array<unknown>` |
| Nulos dentro de un arreglo | Se indican en el arreglo: `json:array<string\|null>` |
| Enteros y decimales mezclados | `number` |
| Entero fuera de 64 bits | `number` |
| Tipos distintos en la misma ruta | `mixed`, con los tipos observados: `json:string\|integer` |
| A veces objeto y a veces texto | `mixed`; también se catalogan los campos del objeto |
| Siempre nulo | `unknown`, `json:null`, admite nulos |
| Nulo o ausente en algún registro | Admite nulos |
| Textos con fecha ISO | `date`; con hora y zona, `datetime`; si hay otros textos, `string` |
| Texto con números ("001") | `string`, sin convertir |
| Más de 1.000 registros | Se infieren los primeros 1.000 y `sample_complete` es `false` |

La nulabilidad es `false` solo si se analizaron todos los registros y el campo siempre
está presente y con valor. En una muestra parcial sin nulos queda sin determinar.
Dentro de un objeto anidado se mide respecto a las veces que aparece ese objeto.

Las rutas son relativas al registro. Una clave con `~` se escribe `~0`, una con `/` se
escribe `~1` y una clave que sea exactamente `*` se escribe `~2`, para no confundirla
con los elementos de un arreglo. Este último escape es propio de la plataforma.
Las claves se conservan tal cual, sin recortar ni normalizar.

## Lo que no se admite

| Motivo | Código | HTTP |
| --- | --- | --- |
| Sintaxis inválida, claves repetidas, comentarios, NaN, otra codificación o una ruta mal escrita | JSON_INVALID | 422 |
| JSON Lines o varios documentos en un archivo | JSON_INVALID | 422 |
| La ruta no existe o pasa por un arreglo | JSON_POINTER_NOT_FOUND | 422 |
| La colección es un escalar, nulo o un arreglo con elementos que no son objetos | JSON_RECORDS_UNSUPPORTED | 422 |
| Claves vacías, con caracteres de control o Unicode incompleto | JSON_RECORDS_UNSUPPORTED | 422 |
| Sin registros o sin ningún campo | JSON_EMPTY | 422 |
| Más de 256 campos, 16 niveles por registro, 64 niveles en el documento, 200 caracteres por nombre o 1.000 por ruta, o un límite interno del parser | JSON_LIMIT_EXCEEDED | 422 |
| Más de 10 MiB | JSON_TOO_LARGE | 413 |
| Otro tipo de contenido o comprimido | JSON_FORMAT | 415 |
| Cuota de 100 archivos o 100 MiB de JSON por proyecto | JSON_QUOTA | 409 |
| Estructura distinta a la ya catalogada | JSON_STRUCTURE_CONFLICT | 409 |

Nunca se recorta una estructura para que quepa: se rechaza completa. La forma de todos
los registros se comprueba aunque queden fuera de la muestra, pero los campos que solo
aparecen después del registro 1.000 no se catalogan. Un objeto usado como diccionario,
con una clave distinta por elemento, genera un campo por clave y puede superar el límite.

## Almacenamiento y migración

Los archivos se guardan como `<uuid>.json` en el directorio privado que ya usa CSV
(`TIC_CATALOGO_CSV_DIRECTORY`), con las mismas condiciones de operación y respaldo.
Se comprueban tamaño y SHA-256 antes de cada descubrimiento. Repetir un descubrimiento
conserva los identificadores y la versión del activo.

La migración V70 crea `catalogo.archivo_json`. La V69 está reservada por M4. Flyway no
admite migraciones fuera de orden, así que V69 debe aplicarse antes que V70 en cada
base, o recibir un número posterior.

## Verificación

`InferidorJsonTests`, `AlmacenJsonLocalTests`, `ServicioJsonTests` y
`JsonHttpPostgresTests`, mediante `python tools/verificar_postgres.py`;
`python tools/validar_contratos.py` valida después las respuestas HTTP reales.
