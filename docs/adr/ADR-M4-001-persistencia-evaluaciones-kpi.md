# ADR-M4-001 — Persistencia de evaluaciones de KPI (reservado V69)

**Estado:** aceptado (borrador de diseño, sin migración SQL asociada)
**Módulo:** 4 (Analítica)
**Autor:** Equipo Data Analytics Enterprise
**Fecha:** 2026-12-28

## Contexto

El módulo M4 evalúa KPIs de negocio sobre activos utilizando lecturas con recibo TC13 y debe persistir el histórico de esas evaluaciones para poder auditar de qué lectura proviene cada valor y regenerar reportes. Hasta la fecha no existe esquema analítico ni migración Flyway que lo cree; el diseño actual en `docs/diseno/m4-analitica-diseno.md` (§3) describe un modelo conceptual sin autorizar tablas.

Este ADR define el esquema lógico de persistencia, reserva explícitamente la migración V69 y deja prohibida la creación de celdas de negocio en el esquema `analitica`.

## Decisión

Se crea el esquema `analitica` con dos tablas de solo inserción:

1. **`analitica.evaluacion_kpi`** — una fila por evaluación de KPI en un activo de un proyecto. Referencia lógicamente el recibo TC13 y el activo del catálogo.
2. **`analitica.evaluacion_kpi_resultado`** — una fila por resultado individual de KPI dentro de una evaluación (permite históricos multi-KPI por evaluación).

### Reglas estructurales

- **Solo inserción:** ninguna de las dos tablas admite `UPDATE` ni `DELETE` sobre filas ya insertadas (histórico inmutable).
- **Cero celdas de negocio:** el esquema `analitica` no almacena filas de los esquemas transaccionales ajenos (`M1`, `M2`, `M3`); solo metadatos de evaluación y referencias lógicas (UUID).
- **FK a `lectura.recibo(read_id, project_id)`:** inmutable por V9/V67 (recibos TC13 son inmutables: solo inserción, triggers de rechazo).
- **FK a `catalogo.activo(id, source_id, project_id)`:** referencia lógica al activo evaluado.
- **Triggers `BEFORE UPDATE OR DELETE`** en `analitica.evaluacion_kpi` y `analitica.evaluacion_kpi_resultado` que llaman a `auditoria.rechazar_cambio_historico()` para garantizar inmutabilidad.
- **Índices:**
  - `idx_evaluacion_kpi_proyecto_fecha` en `(project_id, evaluated_at DESC)` para consultas históricas recientes por proyecto.
  - `idx_evaluacion_kpi_read` en `(read_id)` para localizar la evaluación por recibo TC13.
- **`read_id`** permite auditar de qué lectura TC13 proviene cada valor y consultar recibos sin exponer filas empresariales.

## Migración reservada

- `V69__analitica_persistencia_evaluaciones.sql`: crea el esquema `analitica`, las dos tablas, FKs, triggers e índices descritos.
- `V64–V67`: en `dev` (módulos M1–M3, catálogo, calidad, gobierno).
- `V68`: reservada para TC-17 (cifrado de capturas), no para M4.
- `outOfOrder = false`: la migración V69 se aplica en orden estricto tras V68.

## Alternativas consideradas

- Almacenar celdas de negocio en `analitica`: descartado por la regla de solo lectura de M4 sobre esquemas ajenos y por evitar acoplar el esquema analítico a representaciones de filas de otros módulos.
- Reutilizar `lectura.captura`/`captura_bloque`: descartado, porque esos objetos pertenecen al contenido empresarial de TC13 y no al resultado analítico derivado.

## Consecuencias

- Positivo: histórico inmutable de evaluaciones KPI, trazable al recibo TC13 mediante `read_id`, apto para reportes y auditoría.
- Negativo: requiere creación de esquema y migración Flyway (V69) revisada por el tronco común antes de aplicarse en entornos integrados.
- Ninguna escritura sobre esquemas `M1`, `M2`, `M3`; M4 permanece de solo lectura de datos de negocio.
