# ADR: entradas CSV de Calidad durante la integración del monolito

Fecha: 2 de diciembre de 2026. Estado: adoptado para el flujo de archivos subidos.

## Contexto

El prototipo de M2 tenía identidad, SQL, almacenamiento y frontend propios. El
tronco compartido requiere Java 23, Spring Boot 4.1.2, JDBC, Flyway y un solo
frontend. En esta base existen los contratos y mocks de M1/TC13, pero no sus
proveedores reales de catálogo y extracción. El usuario necesita analizar CSV
subidos y conservar reglas, resultados y seguimiento.

## Decisión

Las pantallas de M2 se montan en el shell existente y usan la sesión, CSRF,
identidad y autorización de TroncoComun. Se conserva el motor determinista de
Calidad. Las escrituras usan JDBC y migraciones V60–V61 del rango reservado.

M2 mantiene una colección explícita `quality-assets` de entradas CSV locales.
Sus identificadores no se presentan como activos publicados de M1. La respuesta
declara `input_kind=M2_CSV_UPLOAD` y `local_input_id`; no fabrica `read_id` ni
`snapshot_id` de TC13. El contrato HTTP usa OpenAPI 3.1.1 y JSON Schema 2020-12.

Los CSV y comentarios de seguimiento se cifran con AES-256-GCM y contexto de
proyecto/registro. Los originales se conservan 30 días en PostgreSQL, sin un
segundo almacén de archivos. Al caducar, se retira el contenido cifrado y se
conservan los metadatos y resultados. Reimportar contenido ya caducado genera
otra entrada, sin cambiar las referencias históricas. Una captura vigente con
idéntico contenido, separador efectivo y tipos se reutiliza.

Las operaciones sobre CSV locales requieren alcance de proyecto. No se añade
un proveedor alternativo del tipo ASSET al registro del tronco, porque entraría
en conflicto con el proveedor de M1. Las consultas de negocio filtran por
`project_id`; el mantenimiento interno descubre únicamente los proyectos con
entradas o trabajos de M2 para después operar dentro de cada proyecto.

Las evaluaciones fijan versiones inmutables, se ejecutan con dos trabajadores y
una cola acotada, y vuelven a comprobar permisos antes de publicar resultados.
Los trabajos pendientes se recuperan desde PostgreSQL; los RUNNING interrumpidos
se marcan fallidos. El panel conserva la última evaluación completada de cada
dimensión, sin promediar reglas ni equiparar COMPLETED con aprobación del activo.

La eliminación explícita de un análisis terminado retira sus resultados,
incidencias y eventos, conserva el CSV y las reglas, y deja auditoría de la
acción. La desactivación de reglas conserva sus versiones históricas.

## Consecuencias y límites

- El flujo de CSV funciona sin simular servicios externos en modo real. El
  modo demo es independiente, usa memoria de la pestaña y no verifica permisos.
- Incorporar activos M1 o lecturas TC13 requiere un adaptador sobre sus APIs
  Java públicas y una conciliación de identificadores. No se accede a sus
  tablas internas ni se usa HTTP interno entre módulos.
- No se publica una aprobación global para M3: hace falta acordar el criterio
  de aprobación y vincular las identidades de los activos. Los resultados de
  reglas seleccionadas no certifican por sí solos todo el activo.
- La migración automática de datos del prototipo no está incluida: requiere
  relacionar sus cuentas, proyectos y activos con las identidades del tronco.
- Los respaldos de M2 deben conservar conjuntamente PostgreSQL y las claves
  externas. Perder las claves impide recuperar evidencia y comentarios.
- HTTPS, la entrega de correos, las cuentas y la política global de sesiones
  pertenecen al despliegue y al tronco común; no se introduce otra identidad.
