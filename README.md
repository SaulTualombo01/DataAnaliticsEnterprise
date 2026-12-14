# DataAnaliticsEnterprise
Página Web que permite el análisis de datos empresariales

## Revisión integrada de Q2

[Paquete de revisión](docs/revision-q2/README.md): matriz de 19 criterios, guion de
demostración, evidencia local y preguntas para M2/M3/M4. Las respuestas y el cierre
Q2 permanecen pendientes. La base funcional revisada es M1 f0d4848 y M0 f509355;
este paquete documental conserva el comportamiento del programa.

## TC-12: lectura CSV real y recibos

[TC-12](docs/contratos/TC12.md) implementa lecturas CSV acotadas de TC13,
concesiones explícitas de contenido y recibos persistentes sin filas. Incluye
gestión administrativa del acceso y lectura desde el diccionario. No concede
contenido automáticamente por rol. El criterio CSV integrado de M1-08 se probó
con API real; capturas, otros conectores y aceptación del equipo quedan pendientes.
El núcleo común está conciliado con M0 como componente opcional: desactivado en
M0 aislado y activo en M1. Véase [conciliación TC-12](docs/Conciliacion_TC12_M0_M1.md).

## M1-08: interfaces reales de fuentes

[Interfaz y flujo](docs/contratos/m1/InterfazFuentes.md): listado/registro/edición,
ciclo de vida, credenciales protegidas, prueba PostgreSQL y descubrimiento CSV/PG
con apertura del diccionario. Desde Frontend usar `npm run dev` y seleccionar un
proyecto autorizado. TC-12 ya cubre la dependencia de lectura CSV real del
componente TC13 en esta rama; no se declara Q2 completo.

## M1-07: archivos CSV y catálogo inferido

[Perfil, API y configuración CSV](docs/contratos/m1/Csv.md): carga acotada de un
archivo UTF-8, referencia por proyecto, fuente CSV y descubrimiento de un dataset
con campos y tipos inferidos. Usa hasta 1.000 filas e indica si cubren todo el
archivo; no entrega celdas ni evalúa calidad. Repetir conserva IDs y versión.
Requiere un directorio local privado configurado por el operador; no se crea
automáticamente. V9 añade el manifiesto, preservando las migraciones anteriores.
M1-08 añade sus pantallas y TC-12 implementa lectura de contenido CSV separada.

## M1-06: conexión y credenciales PostgreSQL

[Contrato y configuración](docs/contratos/m1/ConexionPostgres.md): M1 vincula
credenciales cifradas con TC-11, consulta su estado, las reemplaza/deshabilita/retira
y prueba conexión real. El descubrimiento usa el mismo conector protegido, sin
fallback de contraseñas de entorno. Requiere destinos autorizados y claves TC-11
del operador; TLS verify-full por defecto. No genera claves reales automáticamente.

## M1-05: gestión de fuentes

[FuentesApi y contrato HTTP](docs/contratos/m1/Fuentes.md) implementa alta,
listado/detalle, edición y habilitación/deshabilitación/retiro lógico de fuentes
PostgreSQL/CSV con RBAC, sesión/CSRF, revisión y auditoría atómica. El alta queda
deshabilitada y sin credenciales. M1-06 ya integra conexión/SecretosApi; las pantallas
de fuentes corresponden a M1-08. No se alteran migraciones históricas.

## Interfaz web compartida (Q1 y TC-10)

El contenedor React/TypeScript está en [Frontend](Frontend/README.md). Incluye
navegación para M1–M4, lector de catálogo/diccionario y estados comunes. Desde
Frontend, ejecutar `npm ci` y `npm run dev:demo` para la demostración explícita,
o `npm run dev` para utilizar la sesión real y el proxy de API.

TC-10 incorpora sesión/contexto reales y formularios administrativos de empresas,
cuentas, proyectos, invitaciones, membresías y roles con alcances explícitos.
Consultar [TC-10](docs/contratos/TC10.md) para ejecución, contratos y límites.
Esta rama integra M1-04 con el TC actualizado y publica las lecturas reales
de activos/campos. La rama TC sola conserva su alcance administrativo. Las vistas especializadas M2/M3/M4 siguen pendientes.

[Contenedor y mocks Q1](docs/contratos/ContenedorWebQ1.md) documenta los límites.
El workflow [.github/workflows/ci.yml](.github/workflows/ci.yml) prepara compilación,
pruebas y verificación del frontend; su ejecución remota requiere publicar los cambios.

## Contrato y mock TC13 (Q1)

David Valencia es responsable técnico provisional de TC13. La base técnica
[TC13 1.0.0](docs/contratos/tc13/TC13.md) incluye OpenAPI, JSON Schema, ejemplos y
un mock local para lecturas acotadas, recibos y capturas sintéticas. La revisión
de M2/M3/M4 sigue pendiente. El mock es sintético; el perfil real CSV live
se documenta por separado en TC-12.
Ejecutar `python tools/mock_tc13.py` desde este checkout. El workflow valida
contratos y prueba el mock además de backend y frontend.

## Referencias protegidas (TC-11)

[TC-11](docs/contratos/TC11.md) implementa SecretosApi interna para credenciales
PostgreSQL cifradas, ciclo de vida, revisiones, auditoría y recuperación exclusiva
por callback autorizado. V7 añade el almacén; las claves AES-256 vienen del
entorno del servidor y no hay lectura HTTP de secretos. Sin claves, el resto
del backend arranca y el almacén falla cerrado. La integración con el adaptador de M1 ya está implementada en M1-06;
los formularios de fuentes están disponibles en M1-08 sobre esta rama M1.

## Backend Spring Boot

El primer bloque administrativo de Q2 incorpora ADMIN_EMPRESA y el ámbito
ORGANIZATION: alta/consulta de empresas, designación/revocación por el sistema y
alta/listado de proyectos dentro de la empresa autorizada. Contrato y límites:
[Administración empresarial](docs/contratos/AdministracionEmpresa.md). V4 añade
el sexto rol y seis permisos, sin cambiar las migraciones previas. Las migraciones V5/V6 añaden cuentas/invitaciones y participación funcional.
[TC-08/TC-09](docs/contratos/TC08_TC09.md) describe sus reglas y TC-10 añade
sus pantallas. Correo real y recuperación de contraseña siguen pendientes.

El backend es un monolito modular con Spring Boot 4.1.2. La clase
`org.dataanaliticsent.DataAnaliticsEnterprise` inicia la aplicación y detecta
los componentes de los módulos que se añadan bajo `org.dataanaliticsent`.

M0 se agrupa bajo el paquete `org.dataanaliticsent.TroncoComun`.
La clase principal permanece en `org.dataanaliticsent`, como hermana
de la carpeta TroncoComun. Se conserva Backend/src/main/java como raíz de
fuentes y las pruebas reflejan la nueva jerarquía. Ver
[refactor de M0](docs/Refactor_M0_TroncoComun.md) para imports e integración.

El código, las pruebas y los recursos conservan sus rutas en `Backend/src/`.

M1 está agrupado en `org.dataanaliticsent.Catalogo`, con las capas internas
`aplicacion`, `dominio`, `infraestructura` y `presentacion`. La clase principal
permanece en el paquete padre. Ver [estructura de M1](docs/Refactor_M1_Catalogo.md)
para los imports públicos, las pruebas y la integración con TC.

### Requisitos

- Maven 3.6.3 o superior.
- Compilación para Java 23. En el equipo de David se utiliza el JDK 24 instalado.
- En IntelliJ, seleccionar JDK 24 para el proyecto y para Maven, y recargar el POM.
- PostgreSQL 18 para el entorno validado. La base de plataforma es independiente de las fuentes catalogadas.

### Docker para la base y el servidor (desarrollo local)

Desde la raíz, con Docker Desktop iniciado:

~~~powershell
powershell -ExecutionPolicy Bypass -File .\tools\Preparar-Docker.ps1
docker compose up -d --wait postgres
~~~

La base escucha en localhost:5434, usa el proyecto tic-data, crea data_analytics/data_analytics_app y
conserva datos en su propio volumen. Preparar-Docker genera secretos locales
la primera vez, los conserva después y configura .env con esa conexión. El
servicio Windows5432 y panaderia_db5433 se mantienen separados.

Para construir/levantar también el backend:

~~~powershell
docker compose --profile servidor up -d --build
~~~

Imagen del servidor: data-analitics-enterprise-catalogo:local; puerto8080. El frontend
sigue ejecutándose por separado. [Guía Docker](docs/Docker_Desarrollo.md) detalla
persistencia, credenciales, arranque con IntelliJ y límites de desarrollo.

### Base de datos de desarrollo (alternativa sin Docker)

El entorno Docker anterior de M4 se conserva en docker-compose.m4-legacy.yml,
con proyecto/puerto/volumen independientes. Consulta la [guía M4/TC04](docs/INTEGRACION_M4_TC04.md).
La [conciliación M0–M4](docs/Conciliacion_M0_M4.md), referida a la rama M0, explica la selección automática
de las dos historias V4 y la nueva V8; no se renumeran migraciones aplicadas.

Se utiliza Spring JDBC y Flyway como mecanismo único de migración. Las migraciones
crean los esquemas `identidad`, `contexto`, `autorizacion`, `catalogo`, `auditoria`
y `versionado`; V7 añade `secretos`. Usar una base dedicada y vacía para este proyecto.

Con una cuenta de administración de PostgreSQL, preparar un usuario de desarrollo
sin privilegios de superusuario y su base (nombres de ejemplo):

```sql
CREATE ROLE data_analytics_app LOGIN;
-- En psql: \password data_analytics_app
CREATE DATABASE data_analytics OWNER data_analytics_app;
```

El propietario de esta base de desarrollo puede ejecutar las migraciones. En un
despliegue compartido se deben separar las credenciales de migración y ejecución,
con los permisos mínimos; no utilizar la cuenta superusuario para la aplicación.
No hay cuentas de aplicación, contraseñas ni asignaciones de administrador sembradas.

### Archivo .env del backend

El backend importa automáticamente el archivo
[DataAnaliticsEnterprise/.env](DataAnaliticsEnterprise/.env). Se creó una copia
local inicialmente con contraseña vacía. Preparar-Docker.ps1 la completa para
Docker y ajusta el puerto5434. Para PostgreSQL nativo, configura manualmente
DB_PASSWORD/DB_URL/DB_USER. La plantilla compartida es
[.env.example](DataAnaliticsEnterprise/.env.example). En otra copia del proyecto:

~~~powershell
Copy-Item .\DataAnaliticsEnterprise\.env.example .\DataAnaliticsEnterprise\.env
~~~

El archivo local y sus variantes están excluidos de Git; la plantilla sí se
versiona. No colocar el .env dentro de src/main/resources: no debe empaquetarse
en el JAR. El frontend mantiene su configuración independiente en Frontend.

Se utiliza importación nativa de Spring Boot, con formato Java Properties UTF-8:
CLAVE=valor, sin export ni comillas alrededor del valor. Una barra inversa
literal se escribe duplicada; para un espacio inicial usar escape de espacio.
No pegar credenciales en URLs: usuario/contraseña van en DB_USER/DB_PASSWORD.

Se admite arrancar desde la raíz del repositorio o desde la carpeta del módulo
DataAnaliticsEnterprise. En IntelliJ, usar uno de esos directorios de trabajo.
Si además existe un .env en la raíz, el del módulo tiene prioridad. Las
variables reales del proceso/IntelliJ tienen prioridad sobre el archivo: elimina
una definición antigua o incorrecta en la configuración Run si quieres usar
el valor local. La importación es opcional para CI/despliegues que usan entorno;
el .env no exporta variables a otros procesos.

Desde la raíz, con PostgreSQL activo y el archivo ya completado:

~~~powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-24"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
mvn -f .\DataAnaliticsEnterprise\pom.xml spring-boot:run
~~~

Para local HTTP la plantilla fija SESSION_COOKIE_SECURE=false; en HTTPS usar
true. Invitaciones manuales y bootstrap siguen deshabilitados inicialmente.
No hay una contraseña ni una base de datos creada automáticamente.

La importación y precedencia se apoyan en la
[configuración externa de Spring Boot](https://docs.spring.io/spring-boot/reference/features/external-config.html).

### Ejecutar desde la raíz del repositorio

Este ejemplo usa PostgreSQL nativo en5432. Con Docker, utiliza el .env que
prepara el script (5434), como se explicó arriba. Para configurar el entorno
manualmente en PowerShell, seleccionar el JDK y arrancar el servicio:

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-24"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
$env:DB_URL = "jdbc:postgresql://localhost:5432/data_analytics"
$env:DB_USER = "data_analytics_app"
$dbPassword = Read-Host "Contraseña PostgreSQL" -AsSecureString
$env:DB_PASSWORD = [System.Net.NetworkCredential]::new('', $dbPassword).Password
mvn -f .\DataAnaliticsEnterprise\pom.xml spring-boot:run
```

El servidor escucha en `http://localhost:8080`. La variable de entorno `PORT`
permite cambiar el puerto. Detener con `Ctrl+C`.
M1 publica las consultas GET de activo y campos descritas en
`docs/contratos/CatalogoHttp.md`. No hay página de inicio: una petición a `/`
devuelve HTTP 401 sin sesión, aunque el servicio esté funcionando.

### Probar y empaquetar

Las pruebas unitarias no necesitan PostgreSQL:

```powershell
mvn -f .\DataAnaliticsEnterprise\pom.xml verify
```

Para preparar automáticamente plataforma y origen temporales con todos los fixtures:

```powershell
python .\tools\verificar_postgres.py
```

El mock local se inicia con `python .\tools\mock_catalogo.py`; ver su consumidor
y escenarios en el contrato HTTP. El perfil manual siguiente requiere además preparar
el origen sintético y sus variables TIC_SOURCE_FIXTURE_* según DescubrimientoPostgres.md.

Las pruebas de integración crean datos ficticios. Ejecutarlas **solo en una base
dedicada de pruebas**, configurando DB_URL, DB_USER y DB_PASSWORD para esa base:

```powershell
mvn -f .\DataAnaliticsEnterprise\pom.xml -Ppostgres-it verify
```

Ese perfil incluye migraciones reales, servidor HTTP, integridad de membresías
y alcances, catálogo RBAC e inmutabilidad histórica. Sin el perfil, las pruebas
etiquetadas `postgres` se excluyen expresamente. Para ejecutar el JAR, seleccionar
la base de desarrollo y mantener las variables de conexión:

```powershell
& "$env:JAVA_HOME\bin\java.exe" -jar .\DataAnaliticsEnterprise\target\DataAnaliticsEnterprise-1.0-SNAPSHOT.jar
```

El empaquetado genera un JAR ejecutable con sus dependencias. Flyway valida y
aplica migraciones pendientes al arrancar; no editar una migración ya aplicada.

### Ramas de trabajo y migraciones

La base compartida se mantiene en `modulo0_troncoComun`. Esta rama
`modulo1_catalogo` incorpora sus commits de autenticación y autorización y añade
el dominio, persistencia y proveedor de recursos específico de M1.

- V1: identidad, contexto, roles/asignaciones y mecanismos históricos.
- V1_1: catálogo de cinco roles y 55 permisos; no crea usuarios ni administrador.
- V1_2: alcances PROJECT/SOURCE/ASSET.
- V2: catálogo M1 y claves foráneas de fuentes/activos sobre los alcances.
- V3: credenciales locales protegidas y versión para revocar sesiones.
- V4: administración empresarial, sexto rol y seis permisos nuevos;61 permisos en total.

Usar una base dedicada por conjunto de migraciones. Una base exclusiva de TC que
ya tiene V3 no dispone de V2: no reutilizarla para M1 ni activar migraciones fuera
de orden. Preparar una base nueva o una migración de datos explícita. No reparar
checksums automáticamente. Detalles: `docs/contratos/IntegracionCatalogoTroncoComun.md`.

### Alcance integrado del catálogo

- Dominio M1 independiente de Spring/JDBC y puerto de persistencia interno.
- Registro/consulta de fuente y estado inicial de activo/campos.
- Activo, campos, evento y versión de metadatos en una sola transacción.
- Consultas por proyecto y restricciones contra referencias incompatibles.
- Proveedor M1 de jerarquía real para autorización de fuentes y activos.
- Autenticación local y evaluador RBAC común, sin acceso universal del administrador.

La interfaz Java `CatalogoApi` permite registrar metadatos iniciales, consultar
el activo y listar sus campos con identidad y permisos verificados. Su contrato
está en `docs/contratos/CatalogoApi.md`; los consumidores no importan internals.
El alta recibe metadatos técnicos de una fuente ya registrada; no conecta al origen.
`DescubrimientoPostgresApi` descubre tablas, columnas y claves declaradas en
esquemas PostgreSQL autorizados, sin leer filas empresariales. Publica el lote
con restricciones, versiones y auditoría. Acceso/configuración y límites:
`docs/contratos/DescubrimientoPostgres.md`. `CatalogoApi.listarRestricciones`
permite consultar las claves con permiso de diccionario.
Otros conectores, edición/redescubrimiento estable, TC13 real y pantallas de escritura
continúan pendientes. El contenedor web compartido ya está incorporado. M1-04 publica GET `/api/v1/projects/{project_id}/assets/{asset_id}` y
`/api/v1/projects/{project_id}/assets/{asset_id}/fields`, con sesión real y permisos.
Campos exige metadata_version_id y ofrece paginación por versión; historial requiere
su permiso adicional. OpenAPI, esquemas, ejemplos y mock: `docs/contratos/CatalogoHttp.md`.
M1-04 no publica escrituras. M1-05 incorpora el listado y gestión de fuentes
en su contrato complementario [Fuentes](docs/contratos/m1/Fuentes.md).
El repositorio interno solo se usa detrás de los casos de uso autorizados. La base puede representar
varias asignaciones; los servicios de membresías deberán aplicar un rol funcional por
proyecto y participación dentro de la misma empresa, sin interpretar el esquema como concesión.

V4 amplía la autorización a ORGANIZATION mediante designaciones explícitas de
ADMIN_EMPRESA, sin convertirlas en asignaciones funcionales PROJECT. Las rutas
administrativas nuevas utilizan tc.company.* y tc.company_administrators.*;
los permisos de plataforma anteriores se conservan por compatibilidad del catálogo.

### Autorización interna

Los casos de uso pueden inyectar `AutorizacionApi` para evaluar o exigir un permiso
vigente. La cuenta, membresías, rol, permiso y alcance se consultan en PostgreSQL
en cada evaluación, sin conservar privilegios en una caché o token local.
El UUID del actor procede de `IdentidadActualApi` y la sesión verificada en
servidor; la API de autorización no autentica por sí misma ni acepta peticiones HTTP.

Se distinguen SELF, PLATFORM, PROJECT y ORGANIZATION. El administrador global no hereda acceso
a proyectos. Las funciones propias usan titularidad; los recursos SOURCE/ASSET
usan el proveedor de M1 que resuelve su jerarquía real desde PostgreSQL.
Sin proveedor, con pertenencia incoherente o con múltiples proveedores ambiguos,
la operación no se autoriza. No hay accesos universales para componentes internos.

Las búsquedas y conteos deben aplicar `alcancesPermitidos` a sus consultas; una
lista vacía implica no mostrar datos. La comprobación de un recurso concreto
no habilita listar todo el proyecto. Estados del recurso y reglas funcionales
siguen siendo responsabilidad del caso de uso propietario.

No se publican escrituras HTTP de activos. M1-05 añade la gestión de fuentes. TC-08/09 implementa asignación y
revocación administrativa de roles funcionales. El catálogo de permisos aún
no tiene editor web; su evaluación se actualiza sin reiniciar.

### Autenticación y sesiones

Contrato: `docs/contratos/AutenticacionSesiones.md` y su OpenAPI adyacente.
El actor de los casos de uso se obtiene de `IdentidadActualApi.usuarioId()`;
no debe tomarse de una cabecera o cuerpo enviado por el cliente.

La cookie `TICSESSION` es HttpOnly, SameSite=Lax y Secure por defecto. Usar HTTPS
en el despliegue compartido. Solo para desarrollo local mediante HTTP:

```powershell
$env:SESSION_COOKIE_SECURE = "false"
```

La sesión reside en el servidor de esta instancia: reiniciar la aplicación cierra
las sesiones. Inactividad: 30 minutos; duración absoluta: 8 horas. Se pueden ajustar
con SESSION_TIMEOUT y SESSION_ABSOLUTE_TIMEOUT. No hay remember-me ni JWT.
El cambio de contraseña, la revocación administrativa y los cambios de estado de
cuenta invalidan sesiones anteriores en su siguiente solicitud. Los permisos RBAC
se siguen consultando, por lo que no hay roles obsoletos dentro de la cookie.

Antes de entrar, pedir GET /api/v1/auth/csrf con el mismo almacén de cookies que
se usará después. Enviar el token y la cabecera devueltos al hacer POST login
(formulario URL-encoded con email/password). Después de entrar, volver a pedir
CSRF antes de otra escritura. GET /api/v1/auth/me devuelve solo el perfil propio;
POST logout cierra la sesión. Los errores usan Problem Details con request_id.

La limitación de intentos es local y acotada a esta instancia: 5 por cuenta y 50
por IP en ventana fija de 15 minutos. Parámetros LOGIN_ACCOUNT_LIMIT, LOGIN_IP_LIMIT
y LOGIN_WINDOW. No se confía en X-Forwarded-For libre. Un despliegue con múltiples
instancias o proxy necesita revisar almacenamiento de sesiones y límites compartidos.

#### Inicializar el primer administrador

Solo para una base nueva sin cuentas. Es optativo, no hay contraseña predeterminada:

```powershell
$env:BOOTSTRAP_ADMIN_ENABLED = "true"
$env:BOOTSTRAP_ADMIN_EMAIL = Read-Host "Correo del primer administrador"
$env:BOOTSTRAP_ADMIN_NAME = Read-Host "Nombre"
$adminPassword = Read-Host "Contraseña inicial" -AsSecureString
$env:BOOTSTRAP_ADMIN_PASSWORD = [System.Net.NetworkCredential]::new('', $adminPassword).Password
mvn -f .\DataAnaliticsEnterprise\pom.xml spring-boot:run
```

La contraseña debe tener al menos 15 caracteres y hasta 72 bytes UTF-8; admite
espacios y Unicode. Se guarda con BCrypt coste 12, nunca en claro. Retirar las
variables BOOTSTRAP_ADMIN_* después de inicializar. Si ya existe un administrador
activo, no se cambia su cuenta ni contraseña; si existen cuentas sin administrador,
se exige un procedimiento de recuperación explícito, no una promoción automática.
Todavía no se ofrece recuperación por correo ni CRUD web de cuentas.

Después de integrar futuros cambios comunes, ejecutar las pruebas de M1. Usar bases dedicadas distintas para
ramas con diferentes conjuntos de migraciones; no desactivar la validación Flyway.
Después de cambiar de rama, ejecutar `mvn -f .\DataAnaliticsEnterprise\pom.xml clean verify`
para retirar clases compiladas de la rama anterior; usar `-Ppostgres-it` y una base
de pruebas dedicada para la verificación PostgreSQL completa.

### Evolución y recuperación de migraciones

Flyway mantiene su historial y valida checksums. Las migraciones de este primer
incremento son transaccionales en PostgreSQL; un error revierte la migración que
está fallando, no las versiones anteriores ya confirmadas. Corregir mediante una
nueva migración o un procedimiento revisado según el entorno. `clean` está
deshabilitado. Para una reversión operativa, restaurar el respaldo validado de la
base dedicada; no se incluye borrado automático de esquemas ni un script destructivo.

El estado histórico se almacena como representación tipada versión 1 en JSONB.
Su hash SHA-256 verifica la representación escrita; el comparador semántico para
decidir cambios en un redescubrimiento se desarrollará con ese caso de uso.

## Cuentas e invitaciones (TC, incremento V5)

API de invitaciones/activación, consulta y desactivación de cuentas con
aislamiento por empresa, revocación de acceso y protección del último
administrador. [Contrato y guía](docs/contratos/CuentasInvitaciones.md).
Entrega manual local deshabilitada por defecto; habilitar explícitamente
INVITATION_MANUAL_DELIVERY_ENABLED=true para pruebas, sin envío de correo.
No incluye todavía pantallas administrativas ni roles funcionales por proyecto.

## TC-08/TC-09: edición, membresías, roles y archivo

Backend de participación empresarial/proyectos con un rol funcional vigente,
alcances explícitos, historial, revisión administrativa y contexto personal.
[Guía y contratos](docs/contratos/TC08_TC09.md). V6 es nueva y requiere resolver
conflictos heredados antes de migrar;6 roles/77 permisos en V6.
La conciliación M4 añade m4.kpis.evaluate:78 permisos iniciales en V8. La interfaz se integra
en TC-10. Estos cambios comunes ya están incorporados en esta rama M1.
Desde la integración con main (14/12/2026) el catálogo y TC13 llegan con
V64–V67 sobre una base en V63; ver [integración M1/TC13 V64–V67](docs/Integracion_M1_TC13_V64_V67.md).
Las bases de laboratorio con la numeración M1 anterior (V2/V9/V10) se rechazan.
