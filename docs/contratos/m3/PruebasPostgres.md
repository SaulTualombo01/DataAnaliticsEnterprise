# M3 — Pruebas con PostgreSQL

## Resultado vigente

2 de diciembre de 2026, rama `m3/seguridad-metodos` actualizada desde `dev` (`12a4e27`), PostgreSQL **16**
del `docker-compose.yml` del equipo (la versión anterior, con la migración aún numerada `V35`, también se probó en 18.7):

- **335 pruebas aprobadas, 0 fallos**: las del tronco común, M2, M4 y M3.
- Flyway aplica `V1`–`V9` (tronco y TC13), `V30`–`V34` (M3), `V60`–`V62` (M2) y `V63` (M3) con `data_analytics_app`, sin superusuario.
- Actualización probada sobre una base que ya estaba en `V62`, como las del equipo: aplica solo `V63`, sin errores ni migraciones pendientes.
- Clases de M3 con PostgreSQL:
  - `GobiernoPostgresTests` (7), con los permisos de `V34` y el registro común de `V63`;
  - `PoliticasPostgresTests` (4);
  - `CumplimientoPostgresTests` (2);
  - `LinajePostgresTests` (1);
  - `HistorialPostgresTests` (2);
  - `GobiernoSeguridadPostgresTests` (6), con sesión, CSRF y roles reales; incluye el recorrido de
    todas las operaciones del contrato, el rechazo de métodos y rutas fuera de él y la validación
    del responsable (`owner_id`) con membresías reales.
- Cubren:
  - inmutabilidad de auditoría, versiones y evaluaciones (triggers);
  - unicidad de nombres y reversión completa de la transacción;
  - búsqueda con `%` literal y en `jsonb`;
  - bloqueo por proyecto y ciclos de linaje;
  - comparación de versiones leídas de la base;
  - permisos por rol y métodos HTTP permitidos.

## Entorno: el PostgreSQL del equipo

Se usa el mismo servidor que el resto: `docker-compose.yml` de la raíz, servicio `postgres`,
puerto `5434`, usuario de aplicación `data_analytics_app` sin superusuario.

Las pruebas **no** usan la base de desarrollo `data_analytics`, porque crean datos históricos que no
se pueden borrar. Usan bases propias en el mismo servidor:

| Base | Uso | ¿Vaciar antes de cada ejecución? |
| --- | --- | --- |
| `m3_pruebas` | Base principal de las pruebas | No hace falta |
| `m3_pruebas_upgrade` | `MigracionEmpresaPostgresTests` (actualización desde V3) | **Sí** |
| `tic_reconcile_1` … `tic_reconcile_8` | `ConciliacionPostgresTests` (conciliación V4/V8) | **Sí** |
| `tic_source_test` | `SecretosPostgresTests` (fuente externa simulada, otro usuario) | No hace falta |

## Cómo repetirlo

Desde la raíz del repositorio, en PowerShell, con Docker Desktop encendido.

1. Preparar secretos y levantar PostgreSQL (solo la primera vez o tras `docker compose down -v`):

```powershell
powershell -ExecutionPolicy Bypass -File .\tools\Preparar-Docker.ps1
docker compose up -d --wait postgres
```

2. Crear (o recrear vacías) las bases de prueba. Elegir una contraseña local para el usuario de la
   fuente simulada; no se sube al repositorio:

```powershell
$fuente = "<contraseña local de la fuente simulada>"
$sql = @("DROP DATABASE IF EXISTS m3_pruebas_upgrade WITH (FORCE);", "CREATE DATABASE m3_pruebas_upgrade OWNER data_analytics_app;")
1..8 | ForEach-Object { $sql += "DROP DATABASE IF EXISTS tic_reconcile_$_ WITH (FORCE);"; $sql += "CREATE DATABASE tic_reconcile_$_ OWNER data_analytics_app;" }
$sql | docker compose exec -T postgres psql -U postgres -q
```

   Solo la primera vez, además:

```powershell
"CREATE DATABASE m3_pruebas OWNER data_analytics_app;" | docker compose exec -T postgres psql -U postgres -q
"CREATE ROLE tic_source_test LOGIN NOSUPERUSER PASSWORD '$fuente';" | docker compose exec -T postgres psql -U postgres -q
"CREATE DATABASE tic_source_test OWNER tic_source_test;" | docker compose exec -T postgres psql -U postgres -q
```

3. Ejecutar todas las pruebas. `clean` es necesario: al cambiar de rama pueden quedar en `target/`
   migraciones de otra rama (por ejemplo una `V4` antigua) y Flyway las rechaza:

```powershell
$h = "jdbc:postgresql://127.0.0.1:5434"
$env:DB_URL = "$h/m3_pruebas"
$env:DB_UPGRADE_URL = "$h/m3_pruebas_upgrade"
$env:DB_RECONCILE_BASE = "$h/tic_reconcile_"
$env:DB_USER = "data_analytics_app"
$env:DB_PASSWORD = Get-Content .\.docker\secrets\app_db_password -Raw
$env:TC11_SOURCE_URL = "$h/tic_source_test"
$env:TC11_SOURCE_USER = "tic_source_test"
$env:TC11_SOURCE_PASSWORD = $fuente
mvn -f .\DataAnaliticsEnterprise\pom.xml -Ppostgres-it clean verify
```

Sin `-Ppostgres-it` solo se ejecutan las pruebas que no necesitan base de datos (163).
En este equipo no hay Maven en el PATH: usar el de IntelliJ con `JAVA_HOME` apuntando a su `jbr` y
`MAVEN_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT`.

`docker compose stop` detiene el contenedor y conserva los datos; `docker compose down -v` borra
el volumen, los secretos dejan de servir y hay que volver al paso 1.
