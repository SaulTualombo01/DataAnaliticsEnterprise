# Integración de M0 conciliado en M1

> **Histórico (14/12/2026):** describe la integración en ramas separadas. En `integracion/m1-tc13` el catálogo y TC13 usan V64–V67 y la base Docker común 5434/`tic-data`; ya no existen la V2 ni la V9 de catálogo, la V10 ni `db/migration-lecturas`, y los recibos están en `lectura.recibo`. Ver [Integracion_M1_TC13_V64_V67.md](Integracion_M1_TC13_V64_V67.md).

20 de noviembre de 2026. Bases: M1 41c4dd9 y M0 7f3080b.

## Módulos y funciones disponibles

Catalogo conserva su capitalización, dominio, aplicación, infraestructura y
presentación. Consume identidad, autorización y errores desde
org.dataanaliticsent.TroncoComun. La aplicación principal permanece en
org.dataanaliticsent. No se añaden HTTP internos entre ambos módulos.

Esta rama reúne M1-01..04 y la administración compartida TC-08/09/10,
cuentas/invitaciones, roles y membresías, archivo/lectura histórica y SecretosApi
de TC-11. M1 mantiene descubrimiento PostgreSQL acotado y dos lecturas HTTP de
activos/campos; no se publica todavía el CRUD HTTP de fuentes. TC-11 está
disponible, pero el conector actual de M1 sigue usando referencias configuradas
por entorno: integrarlo con SecretosApi corresponde a M1-05/06.

El permiso y las rutas compartidas M4 se conservan con sesión/CSRF y controles
por proyecto. El controlador de negocio M4 sigue en su rama; TC13 continúa
siendo contrato y mock. No se declaran implementados estos servicios por el merge.

## Migraciones y base dedicada

Se preservan V2 de M1 y las dos V4 históricas sin alterar contenido/checksums.
ConfiguracionMigraciones elige la V4 correspondiente por historial. La instalación
nueva de M1 aplica V1, V1.1, V1.2, V2, V3, V4 M0, V5, V6, V7 y V8.
Una base M1 que ya tiene V2 y V4 M0 puede avanzar normalmente hasta V8.
La ruta alternativa M4 requiere también que V2 ya forme parte de su historial;
se conserva V4 M4 y se aplica V4.1 para la administración empresarial.

Una base solo M0 V8 o solo M4 V4 sin V2 no se puede reutilizar directamente:
V2 quedaría por debajo de su versión ya aplicada. Flyway rechaza esa actualización.
Usar una base M1 dedicada nueva o planificar una migración de datos revisada.
No usar repair, outOfOrder, baseline ni cambiar números para forzar su arranque.
Las pruebas reproducen y comprueban el rechazo sin crear tablas M1 ni alterar V4.

Los programas que construyen Flyway directamente deben seleccionar las ubicaciones
correctas o llamar ConfiguracionMigraciones.preparar antes de load(). La aplicación
Spring Boot lo hace automáticamente. Clean continúa deshabilitado en la base.

## Ejecutar M1 con Docker

El Compose de esta rama es independiente del de M0:

| Elemento | M1 | M0 |
| --- | --- | --- |
| Proyecto Compose | tic-catalogo | tic-data |
| PostgreSQL local | 127.0.0.1:5435 | 127.0.0.1:5434 |
| Volumen por defecto | tic-catalogo_postgres_data | tic-data_postgres_data |
| Imagen backend | data-analitics-enterprise-catalogo:local | data-analitics-enterprise-tc:local |

Ambos usan PostgreSQL16-alpine y nombres SQL data_analytics/data_analytics_app,
en servidores y volúmenes distintos. No copiar el volumen M0 a este entorno.
No sobrescribir un .env existente sin revisar su conexión; la integración no
cambia automáticamente credenciales locales.

Desde la raíz del worktree de modulo1_catalogo, con Docker Desktop disponible:

~~~powershell
powershell -ExecutionPolicy Bypass -File .\tools\Preparar-Docker.ps1
docker compose up -d --wait postgres
docker compose --profile servidor up -d --build
~~~

Preparar-Docker conserva secretos existentes y rechaza regenerarlos si existe
un volumen de M1 sin sus archivos originales. Configura el backend local para
localhost5435. El backend contenedor usa la conexión de su red Compose.
Solo uno de los backends locales puede publicar el puerto8080 a la vez.
El Compose legado de M4 queda como referencia del entorno anterior; no usar su
base sin V2 directamente con esta rama.

Para ejecutar fuera de Docker, configurar una base M1 dedicada en
DataAnaliticsEnterprise/.env y usar JDK24/release23:

~~~powershell
mvn -f .\DataAnaliticsEnterprise\pom.xml clean verify
mvn -f .\DataAnaliticsEnterprise\pom.xml spring-boot:run
~~~

El frontend compartido está en Frontend:

~~~powershell
cd Frontend
npm ci
npm run dev
~~~

Usa la API real en8080 por proxy. npm run dev:demo activa datos sintéticos de
forma explícita. La primera cuenta administrativa requiere el bootstrap optativo
documentado en README; no existe contraseña predeterminada. Las pantallas del
CRUD de fuentes M1 siguen pendientes.

## Regresión conjunta

~~~powershell
python tools/verificar_postgres.py
~~~

El verificador prepara un clúster temporal con bases independientes para plataforma,
origen PostgreSQL de M1, conexión TC-11, actualización empresarial y diez casos
de historia Flyway. Ejecuta la suite conjunta, empaqueta y prueba el JAR, y detiene
los procesos propios al terminar. Nunca usa una base empresarial existente.

Las pruebas comunes de participación y secretos usan recursos M1 persistidos y
su proveedor real de jerarquía. No se eliminan FK ni se permiten dos proveedores
ambiguos para hacer pasar las pruebas. Los sustitutos de TC-11 solo describen
destinos de prueba, hasta incorporar el proveedor real en M1-06.

Se comprueban: actualización M1 conservando fuente/identidad/auditoría; ambas V4;
rechazo de bases sin V2; alcances SOURCE/ASSET; lectura histórica de campos en un
proyecto archivado desde la API TC; rechazo de descubrimiento en archivo; revocación
administrativa real aplicada a M1 con la misma cookie. Los contratos HTTP de
catálogo siguen en1.0.0 y las respuestas reales se validan con JSON Schema.

El resultado de ejecución y commit final se registra en el contexto TIC.
Siguiente: M1-05 gestión de fuentes y M1-06 conexión con SecretosApi; posteriormente
CSV/TC13 real según dependencias y capacidad del cronograma.

Resultado local:258 pruebas conjuntas, cero fallos/errores/omisiones; JAR con
arranque HTTP correcto;27 pruebas frontend; compilaciones real/demo y5 E2E
de navegación correctos. El recorrido TC-10 con API real, JAR, Chrome y base
temporal también pasó. Se validaron40 respuestas HTTP M1 y los contratos TC.
Compose y sintaxis del preparador PowerShell válidos; imagen Docker pendiente
de reconstrucción porque el motor Linux no estuvo disponible.
