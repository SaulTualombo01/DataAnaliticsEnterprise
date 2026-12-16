# Conciliación del núcleo TC-12 entre M0 y M1

> **Histórico (14/12/2026):** describe la integración en ramas separadas. En `integracion/m1-tc13` el catálogo y TC13 usan V64–V67 y la base Docker común 5434/`tic-data`; ya no existen la V2 ni la V9 de catálogo, la V10 ni `db/migration-lecturas`, y los recibos están en `lectura.recibo`. Ver [Integracion_M1_TC13_V64_V67.md](Integracion_M1_TC13_V64_V67.md).

21 de noviembre de 2026. Bases locales: M0 7f3080b y M1 ea93726.
La conciliación conserva dos artefactos: TC aislado y aplicación integrada con
catálogo. No incorpora el código privado de M1 en la rama del tronco común.
Son variantes de desarrollo por rama; el despliegue de la plataforma completa
se mantiene como un único monolito modular integrado.

## Decisión

TC-12 necesita las fuentes, activos, versiones y manifiestos de M1. Su V10 tiene
claves foráneas a ese catálogo. Copiarla al conjunto obligatorio de M0 haría fallar
el arranque porque M0 no incluye V2/V9. Se comparte el núcleo mediante un
componente opcional con activación explícita, manteniendo las referencias fuertes
en la aplicación integrada. No se crean tablas ficticias ni se debilitan esas FK.

| Artefacto | tic.reads.enabled inicial | Migración activa final | Permisos definidos | Interfaz |
| --- | --- | --- | --- | --- |
| M0 aislado | false | V8, según historia V4 M0/M4 | 78 | Administración TC-10; sin lector CSV ni formulario de concesión. |
| M1 integrado | true | V10 | 83 | TC-10, fuentes/diccionario M1 y lectura/concesiones TC-12. |

La propiedad se configura como TIC_READS_ENABLED en el proceso. No es un permiso
de usuario ni sustituye RBAC. No se modificó .env ni se activó en bases existentes.
No cambiarla a true en M0 aislado: faltan catálogo y sus migraciones. El arranque
lo rechaza antes de migrar. Un artefacto con V10 ya aplicada exige TC-12 habilitado;
desactivarlo bloquea el arranque, sin omitir historia, ejecutar repair o borrar datos.

## Código compartido y límites

Ambas ramas contienen las mismas interfaces, casos de uso, parser CSV, codec,
repositorios de concesiones/recibos, controladores y límites de TC-12 bajo
TroncoComun/lecturas. Sus componentes Spring son condicionales a la propiedad.
M0 incorpora commons-csv 1.14.1, la misma dependencia ya fijada en M1.

Los adaptadores comunes de permisos y participación también coinciden. Con
TC-12 desactivado no consultan concesion_contenido ni conceden alcances tc13.*.
Los restantes permisos y capacidades administrativas mantienen sus consultas.
No hay una concesión implícita por ser administrador o por acceder a metadatos.

M0 admite únicamente los cuatro patrones HTTP exactos de reads/concesiones
añadidos por TC-12, siempre bajo sesión/CSRF; con el componente desactivado no
hay controladores registrados para ellos. Se conserva anyRequest().denyAll().
No se copian los patrones de fuentes/catálogo ni los controladores M1 a M0.

ProveedorCsvLecturas y el almacén de archivos permanecen en M1. TC no importa
clases privadas del catálogo. M2/M4 consumen LecturasApi cuando se integren en
el artefacto habilitado, sin llamar directamente a la SPI para eludir permisos.
M0 aislado no ofrece un bean LecturasApi; los módulos que lo requieren se integran
con el perfil completo, no con un sustituto que devuelva datos ficticios.

Los contratos TC13 y content-grants 1.0.0 se comparten, junto a sus pruebas de
codec/parser/límites. Las pantallas del diccionario y concesiones conservan su
integración real en M1; no se trasladan controles inoperantes a M0.

## V10 y Flyway

V10__lecturas_csv_y_concesiones_explicitas.sql se conserva con exactamente el
mismo contenido y nombre. Su ubicación pasa de db/migration a
db/migration-lecturas, presente en ambos artefactos. Solo se selecciona cuando
TC-12 está habilitado y los recursos V2/V9 del catálogo están presentes.
No se cambió SQL aplicado, versión, checksum, FK, permisos o esquema de recibos.

ConfiguracionMigraciones mantiene la selección histórica V4 de M0/M4 y añade
la ubicación opcional. Sigue validando checksums, rechazando ubicaciones mezcladas
y manteniendo clean deshabilitado. La detección del historial es de solo lectura.
Una V10 desconocida/fallida también bloquea el arranque para revisión.

El arranque Spring pasa la propiedad explícita. Para clientes Java manuales:

```java
ConfiguracionMigraciones.preparar(configuracion, lecturasHabilitadas);
Flyway flyway = configuracion.load();
```

La sobrecarga previa preparar(configuracion) conserva compatibilidad: elige el
perfil por la presencia conjunta de los recursos V2/V9 en ese artefacto. No lee
configuración de Spring ni variables de entorno de los clientes Java manuales.
No escanear recursivamente todas las carpetas db; los dos linajes V4 son alternativos.

La prueba de reubicación instala V10 desde una ubicación de archivo anterior,
registra todos los scripts/checksums y valida el mismo historial desde la nueva
ubicación con cero migraciones pendientes. Las bases de estas pruebas son propias.

## Comprobación reproducible

JDK24 con release23, Maven, PostgreSQL18 y dependencias frontend ya instalados:

```powershell
# En M0: clúster temporal propio, TC-12 desactivado.
python tools/verificar_postgres_tc.py
python tools/verificar_tc10.py

# En M1: clúster/origen temporales propios, TC-12 habilitado.
python tools/verificar_postgres.py
$env:TIC_VERIFY_TC12='true'
python tools/verificar_tc10.py
```

Los verificadores fijan el perfil en sus procesos para no heredar opciones
privadas del equipo. No modifican servicios, volúmenes ni bases existentes.
Las pruebas compartidas comprueban presencia/ausencia de beans, controladores,
tablas, permisos, consultas de capacidades sin tabla opcional y rechazo de una
opción incompatible sin cambiar el historial. La suite M1 conserva autorización,
concesiones, lectura real, integridad, revocación y archivo de proyecto.
Los resultados y commits concretos se registran en la memoria TIC de David.

## Trabajo posterior

La conciliación comparte el núcleo, pero no fusiona ambas aplicaciones ni migra
datos de M0 a M1. Una base M0 avanzada a V8 carece de V2: integrarla posteriormente
con el catálogo requiere un plan de migración específico. Esta entrega no declara
soportada esa conversión y no habilita outOfOrder/baseline/repair para forzarla.
Conservar bases y perfiles separados hasta revisar ese plan y su restauración.

Siguiente avance funcional: preparar la revisión de LecturasApi y raw_cells_v1
con M2/M4 y los casos completo, parcial, vacío, denegado y revocado usando datos
sintéticos. La ejecución consultable real ya está; la aceptación de los compañeros
no puede sustituirse por un mock. Las capturas persistentes requieren acordar con
Claudio retención, cifrado, expiración y auditoría antes de implementarlas.
