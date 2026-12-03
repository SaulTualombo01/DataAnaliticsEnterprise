# M2 Calidad en el proyecto unificado

Actualizado: 2 de diciembre de 2026. Base: `dev`, commit `2479df9`.
Rama de integración: `feat/m2-base-jdbc`.

## Qué está integrado

- Vista de Calidad en los shells real y demo: panel, reglas, evaluaciones e incidencias.
- CSV UTF-8 de hasta 10 MB y 10.000 filas, revisión previa y tipos Texto/Número/Correo/Fecha-hora.
- Deduplicación de entradas vigentes por contenido, separador y tipos.
- Reglas guardadas en PostgreSQL, renombrado, activación/desactivación y versiones inmutables.
- Nueve condiciones del motor anterior para seis dimensiones, incluidas referencias entre CSV locales del mismo proyecto.
- Asistente de evaluación con versiones fijadas, idempotencia, cola persistente y estados QUEUED/RUNNING/COMPLETED/FAILED.
- Panel con la última evaluación completada por dimensión: evaluar Validez conserva la medición anterior de Unicidad.
- Historial con filtros por activo, fecha y estado; detalle de métricas y versiones aplicadas.
- Incidencias de todas las ejecuciones, filtros, páginas, seguimiento con revisión y evidencia bajo solicitud explícita.
- Eliminación confirmada de análisis terminados e incidencias asociadas; conserva CSV, reglas y auditoría de la eliminación.
- Cifrado de originales y comentarios; retención automática de CSV durante 30 días.
- Sesiones, CSRF y permisos del tronco, siete permisos m2.*, SQL parametrizado y aislamiento por proyecto.
- Tailwind/shadcn, Motion, Recharts, esqueletos de carga y notificaciones reutilizados dentro del frontend único.
- Contrato OpenAPI autocontenido compatible con Swagger en `docs/contratos/m2/quality.openapi.json`.

No se añadieron usuarios, proyectos, activos ni reglas de ejemplo a las migraciones.
El proyecto anterior y sus carpetas se conservan como referencia; sus datos no se copian automáticamente a la base unificada.

## Abrir el checkout correcto

Desde IntelliJ abre la raíz:

```text
C:\Users\MY LENOVO\.codex\worktrees\integracion-m4\DataAnaliticsEnterprise
```

Importa `DataAnaliticsEnterprise/pom.xml` como Maven. Configura Project SDK y Maven Runner con Java 23.
Necesitas Node >=22.12 y Docker Desktop iniciado. Comprueba `mvn -v` antes de ejecutar pruebas.

## Ejecutar en modo real desde IntelliJ

En la terminal, desde esa raíz:

```powershell
powershell -ExecutionPolicy Bypass -File .\tools\Preparar-Docker.ps1
docker compose up -d --wait postgres
```

El script conserva las contraseñas existentes, prepara `.docker/secrets/m2_csv_key`
y actualiza la conexión y `M2_CSV_KEY` en `DataAnaliticsEnterprise/.env`, excluido de Git.
No imprime secretos. Conserva el archivo original de la clave: no lo regeneres
para intentar corregir errores de acceso a evidencia anterior.

Arranca `org.dataanaliticsent.DataAnaliticsEnterprise` desde IntelliJ. Alternativa por terminal:

```powershell
mvn -f DataAnaliticsEnterprise/pom.xml spring-boot:run
```

Usa como directorio de trabajo la raíz o el módulo Maven, para que Spring encuentre
el `.env` del módulo. Flyway aplica V60, V61 y V62; no ejecutes SQL manual ni `repair`.
PostgreSQL local de este Compose usa puerto 5434; la API escucha en 8080.

En otra terminal desde la raíz:

```powershell
npm --prefix Frontend ci
npm --prefix Frontend run dev
```

Abre **http://127.0.0.1:5173/**. Inicia sesión, selecciona tu proyecto y espera
la confirmación antes de abrir **M2 Calidad**. Para crear reglas, subir CSV y
analizar, tu cuenta necesita el rol **ANALISTA_CALIDAD** en ese proyecto con
alcance PROJECT. ADMIN_SISTEMA por sí solo no concede acceso a Calidad.

Si la base está vacía, crea primero el administrador mediante la configuración
oficial de bootstrap: `BOOTSTRAP_ADMIN_ENABLED=true`, `BOOTSTRAP_ADMIN_EMAIL`,
`BOOTSTRAP_ADMIN_NAME` y `BOOTSTRAP_ADMIN_PASSWORD` en el entorno de la ejecución
local de IntelliJ. Utiliza una contraseña que cumpla la política del tronco.
Después deshabilita el bootstrap y configura empresa, pertenencia al proyecto
y rol funcional mediante la administración compartida. No hay credenciales
universales ni un usuario de Calidad creado por la migración.
Consulta también `docs/Docker_Desarrollo.md` y `docs/contratos/CuentasInvitaciones.md`
para el alta y activación de cuentas del tronco.

Con cuentas y permisos ya configurados, puedes ejecutar también el backend en Docker:

```powershell
docker compose --profile servidor up -d --build
```

En ese caso detén la ejecución de IntelliJ que ocupa 8080. El Compose monta la
misma clave CSV como secreto. El bootstrap está deshabilitado en este Compose;
para una base vacía usa el procedimiento local descrito arriba.

## Probar el flujo de Calidad

1. Abre Calidad y pulsa **Subir CSV**. Selecciona el archivo y revisa sus columnas.
2. Confirma los tipos sugeridos: Número para cantidades, Correo para direcciones y Fecha/hora para instantes ISO 8601 con zona. Conserva códigos y cédulas como Texto.
3. Importa y crea las reglas en la pestaña **Reglas**, con su condición y umbral.
4. En **Nueva evaluación**, selecciona el archivo, las reglas y revisa las versiones antes de confirmar.
5. Espera a COMPLETED o FAILED. El resultado indica cumplimiento de las reglas seleccionadas.
6. Evalúa otra dimensión y vuelve al **Panel**: las dos mediciones deben permanecer visibles.
7. Abre **Incidencias** para filtrar errores por regla, campo, fila, dimensión o estado.
8. Consulta **Ver evidencia** solo cuando la necesites y registra el seguimiento.
9. Recarga la página: en modo real el CSV, las reglas, evaluaciones y seguimiento siguen en PostgreSQL.

Para referencias entre CSV, sube también el CSV de referencia al mismo proyecto.
Usa su identificador y versión de metadatos mostrados al revisar el alcance.
En FOREIGN_KEY, `reference_key` identifica la clave del CSV evaluado y
`reference_field` la clave del CSV de referencia. En REFERENCE_EQUALS se exige
el mismo nombre de clave en ambos archivos; `reference_field` indica el valor
confiable de la referencia. La clave de referencia debe ser única y no nula.

## Compatibilidad de campos y reglas

La selección se controla en el formulario y se comprueba otra vez en el backend
al crear una regla, guardar una versión e iniciar una evaluación:

- Rango numérico, correo, valores permitidos, referencia y vigencia: un campo.
- Igualdad entre campos: exactamente dos y del mismo tipo.
- Valores obligatorios y clave única: entre uno y veinte campos; se permiten claves compuestas.
- Rango numérico exige NUMBER; correo exige EMAIL; vigencia exige DATE.
- Las claves y los valores comparados con otro CSV deben tener tipos compatibles.
  La clave local de FOREIGN_KEY coincide con el campo evaluado; la tolerancia
  solo se ofrece para comparación numérica con referencia.

La revisión del CSV sugiere tipos por encabezados y valores, sin convertir
identificadores ni quitar registros incorrectos. Revisa las sugerencias antes
de importar: la restricción utiliza el tipo confirmado, no el nombre del campo.
Los campos Correo y Fecha/hora conservan sus cadenas originales; la fecha/hora
del motor requiere zona, por ejemplo `2026-12-02T10:00:00Z`.
Los valores permitidos numéricos comparan por valor (`1` equivale a `1.00`);
los códigos de texto se comparan literalmente.

Al cambiar la condición se limpia la selección. Al alcanzar su límite se
deshabilitan los otros campos; desmarca uno para sustituirlo. El formulario
también impide rangos cuyo mínimo supere al máximo.

Los CSV anteriores conservan sus tipos originales e historial. V62 permite
resolver su perfil para reglas sobre el mismo archivo conservado: correo y edad
ya no quedan bloqueados solo porque la importación antigua los declarase TEXT.
No hace falta volver a subirlos ni crear otro activo. Reinicia el backend y pulsa
Actualizar archivos para consultar el perfil resuelto. Las importaciones nuevas
respetan los tipos que confirmes explícitamente. Cada evaluación congela el perfil
que usa, para conservar la interpretación de sus resultados y evidencia.
Consulta `docs/ADR_M2_Tipos_CSV_Legados.md`.

## Swagger

Activa `SWAGGER_ENABLED=true` en el entorno del backend local de IntelliJ y reinícialo.
Después de iniciar sesión en el frontend con el mismo host `127.0.0.1`, abre
**http://127.0.0.1:8080/swagger-ui/index.html**. Swagger exige la sesión existente.
Utiliza el contrato versionado de Calidad; no carga el ejemplo Petstore.

Para escrituras, consulta `/api/v1/auth/csrf` y utiliza su token en el parámetro
`X-CSRF-TOKEN` de la operación. Se conservan las mismas verificaciones de permisos,
proyecto, revisión e idempotencia que aplica el frontend.

La UI está deshabilitada de forma predeterminada en despliegues. En Docker se
activa mediante `SWAGGER_ENABLED=true` en el entorno de Compose y recreando el
backend. El recurso empacado del contrato se compara con su fuente en CI para
evitar divergencias. Se usa springdoc 3.2.1, cuya [matriz oficial](https://springdoc.org/#what-is-the-compatibility-matrix-of-springdoc-openapi-with-spring-boot)
incluye Spring Boot 4.1.x.

## Modo demo

```powershell
npm --prefix Frontend run dev:demo
```

Calidad funciona con archivos que subas a esa pestaña y no trae datos de prueba
precargados. Su estado se mantiene solo en memoria: **recargar elimina los cambios
de demo**. Usa `npm run dev` y el backend real para conservar información.
La demo no prueba RBAC ni sustituye el motor Java para validar resultados reales.

## Pruebas reproducibles sin tocar la base habitual

Con JDK 23 en `JAVA_HOME`, Maven, Node, dependencias del frontend y Chromium de
Playwright instalados:

```powershell
powershell -ExecutionPolicy Bypass -File .\tools\Verificar-Calidad.ps1 -Navegador
```

El script crea un contenedor PostgreSQL 18 temporal, un rol sin superusuario,
las bases exclusivas de las pruebas y un contexto ficticio para el navegador.
Ejecuta la regresión completa, arranca un backend temporal en otro puerto y
prueba el frontend real en 4175. Al terminar detiene su backend y elimina
únicamente su contenedor y volumen temporales. Conserva los entornos habituales.

Para ejecutar solo las pruebas de M2, añade `-SoloM2`. Para las pruebas del shell
con demo y de frontend:

```powershell
npm --prefix Frontend run typecheck
npm --prefix Frontend run lint
npm --prefix Frontend test
npm --prefix Frontend run test:e2e -- --workers=2
```

Los informes Maven están en `DataAnaliticsEnterprise/target/surefire-reports`;
las capturas y trazas de navegador, en `Frontend/test-results`. Ambas rutas se
excluyen de Git. La prueba de carga verifica cinco sesiones y un CSV de 10.000
filas; no equivale a una certificación de capacidad del entorno productivo.

## Retención, claves y límites

Los CSV originales se cifran dentro de PostgreSQL. Después de 30 días se retira
su contenido; permanecen indicadores, metadatos, reglas e historial. Un CSV
idéntico que vuelva a subirse después de caducar recibe otra identidad.

Las claves se mantienen fuera del repositorio. El anillo opcional `M2_CSV_KEYS`
admite un objeto JSON de identificador a clave Base64 de 32 bytes;
`M2_CSV_ACTIVE_KEY` elige la clave de nuevas escrituras. Conserva las claves
anteriores para poder leer sus sobres. El Compose de desarrollo monta por
separado la clave v1; otras claves requieren sus secretos/configuración externa.
Un respaldo útil incluye PostgreSQL y todas las claves necesarias. No publiques
`.env`, `.docker/secrets`, volcados ni evidencias de usuarios.

La cola admite diez trabajos pendientes por proyecto y dos trabajadores. El
motor aplica límites de tiempo, unidades de trabajo e incidencias; los JSON
están acotados a 256 KB y los CSV a 10 MB/10.000 filas. Las listas de reglas,
evaluaciones e incidencias se paginan. El selector de entradas devuelve hasta
1.000 archivos del proyecto. Las operaciones de CSV requieren alcance PROJECT.

M1/TC13 reales, la publicación de aprobación global para M3, la migración de
datos del prototipo y las verificaciones de despliegue/recuperación productivos
siguen siendo trabajos separados. Consulta `docs/ADR_M2_Entradas_CSV_Unificado.md`.
Graphify no estaba instalado al preparar esta integración.

## Verificación local del 2 de diciembre de 2026

- Maven `clean verify -Ppostgres-it`: 322 pruebas, cero fallos, errores u omisiones;
  incluye 48 pruebas de M2. PostgreSQL temporal 18.7 con rol sin superusuario.
- Frontend: 37 pruebas unitarias, comprobación de tipos y compilaciones real/demo aprobadas.
  ESLint termina sin errores; conserva 12 advertencias que deben revisarse por separado.
- Playwright: 12 recorridos del shell/demo y dos recorridos con backend y PostgreSQL reales aprobados.
  Verifican persistencia de reglas tras recargar, dos dimensiones visibles,
  evidencia bajo solicitud, eliminación de análisis, las 19 operaciones en Swagger
  y reglas de correo/rango numérico sobre el mismo CSV anterior, sin volver a subirlo.
- Compatibilidad: selección limitada por condición, tipos incompatibles rechazados por
  HTTP al crear/versionar/evaluar, claves de texto conservadas y errores de celdas
  numéricas incluidos en la medición. Las versiones incompatibles con tipos confirmados
  no se ejecutan; los archivos antiguos resuelven su perfil sin reescribir el original
  ni reinterpretar resultados o evidencia históricos.
- Contratos de M2, M1 y TC13, y evidencias HTTP del tronco validados.
- Revisión visual del panel real y comprobación de eliminación del contenedor temporal completadas.

El asistente impide avanzar mientras consulta la entrada del CSV. Se comprobó
el flujo desde el shell compartido, sin utilizar el frontend anterior.
Los archivos ficticios de estas pruebas se crean únicamente en sus entornos aislados.
Estas verificaciones locales no sustituyen el CI remoto ni una prueba de restauración
del despliegue habitual; el Compose existente conserva su imagen PostgreSQL 16
para no alterar el formato del volumen de desarrollo.

## Revisión y publicación

`main` y `dev` tienen protección de PR, una aprobación y los checks `contracts`,
`backend` y `frontend`. El CI propuesto añade validación de contratos de M2,
PostgreSQL y un navegador real al job backend, y tipos/lint al frontend.
Su resultado remoto se comprobará cuando se publique el PR.

No se ejecuta commit ni push sin la directiva literal exigida por la sección 8
de `CLAUDE.md`: `AUTORIZADO PARA HACER COMMIT`.
