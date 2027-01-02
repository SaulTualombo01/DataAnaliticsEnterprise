# M1-09: conector de metadatos MySQL

Reutiliza el patrón PostgreSQL de M1-06/M1-08. Solo lee metadatos: no lee ni copia filas empresariales.

## Fuente

- `type: "mysql"` con la misma configuración que PostgreSQL: `host`, `port`, `database` y `sslmode` (`verify-full` o `disable`).
- `sslmode=disable` solo se admite en `localhost`/`127.0.0.1` con `TIC_SECRETS_ALLOW_LOCAL_INSECURE=true`.
- No se aceptan las bases de sistema (`mysql`, `information_schema`, `performance_schema`, `sys`), ni nombres de base de más de 64 caracteres.

## Destinos permitidos

`TIC_CATALOGO_MYSQL_ALLOWED_TARGETS` es una lista JSON exacta, **separada** de la de PostgreSQL. Así, un destino autorizado para un motor no habilita el otro. Si la lista está vacía, se deniegan todas las conexiones.

```json
[{"host":"db.empresa.local","port":3306,"database":"ventas","sslmode":"verify-full"}]
```

## Credenciales

Se usa TC-11 sin cambios: `PUT …/credentials`, `POST …/connection-tests` y el mismo cifrado AES-GCM vinculado a la fuente y al destino. El material nunca se devuelve.

La conexión JDBC MySQL:
- usa `sslMode=VERIFY_IDENTITY`, salvo en el laboratorio local;
- desactiva `LOAD DATA LOCAL`, las consultas múltiples y la deserialización automática;
- aplica los mismos límites de tiempo y cupos de conexión que PostgreSQL.

## Descubrimiento

`POST /api/v1/projects/{project_id}/sources/{source_id}/mysql-discoveries` con `{"expected_revision": n}`. El contrato está en `postgres-discovery.openapi.json` (`discoverMysqlMetadata`).

- **Alcance:** la base configurada en la fuente. No se reciben esquemas.
- **Lectura de `information_schema`:**
  - tablas base (`TABLE_TYPE='BASE TABLE'`, sin vistas);
  - columnas, con `COLUMN_TYPE` como tipo nativo;
  - claves PK, UNIQUE y FK.
- **Visibilidad:** MySQL solo expone las tablas sobre las que la cuenta tiene algún privilegio. Una FK hacia una tabla no visible queda como `NOT_ACCESSIBLE`, sin nombre de columna destino.
- **Tipos lógicos:**

  | MySQL | Tipo lógico |
  | --- | --- |
  | `tinyint(1)`, `bit(1)` | boolean |
  | Enteros y `year` | integer |
  | `decimal`, `float`, `double` | number |
  | `date` | date |
  | `datetime`, `timestamp` | datetime |
  | Texto, `enum` y `set` | string |
  | `json`, binarios, `time` y espaciales | unknown |

## Verificación

`python tools/verificar_postgres.py` arranca un `mysqld` temporal propio, con `--no-defaults`, solo en loopback, y `DescubrimientoMysqlTests` lo usa. Requiere MySQL Server 8 instalado; si está en otra ruta, se indica con `MYSQL_BIN`.

En CI, `tools/Verificar-Calidad.ps1` usa un contenedor `mysql:8.4` temporal. La cuenta de prueba solo tiene `SELECT` en algunas tablas, para comprobar que las demás no aparecen.
