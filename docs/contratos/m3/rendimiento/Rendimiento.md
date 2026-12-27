# Rendimiento y respaldos de M3

Medición del 25-12-2026 sobre el backend real (rama `m3/politicas-pantalla`, commit `02006f6`) con datos
sintéticos. No son datos de negocio: miden la capacidad de las consultas de M3, no indicadores.

## Entorno

- Portátil de desarrollo (Windows 11, 24 hilos), backend con `mvn spring-boot:run` en el mismo equipo.
- PostgreSQL 16.16 del contenedor del equipo (`tic-data-postgres-1`, puerto 5434), base dedicada
  `m3_pantalla_real` con migraciones hasta V63. Nunca la base de desarrollo compartida.
- Usuario con la función `RESPONSABLE_GOBIERNO` y sesión real (cookie `TICSESSION` + CSRF).

## Datos de carga

[`semilla.sql`](semilla.sql) genera identificadores deterministas (md5) para repetir la medición:

| Tabla | Filas | Detalle |
|---|---:|---|
| `gobierno.politica` | 10 002 | 5 000 por proyecto en dos proyectos, todas las categorías y estados |
| `gobierno.regla_politica` | 20 002 | 2 reglas por política |
| `versionado.version_recurso` | 14 490 | una política con 300 versiones encadenadas |
| `auditoria.evento` | 400 063 | 200 000 por proyecto en 90 días, 8 acciones y 3 resultados |
| `gobierno.relacion_linaje` | 4 184 | árbol de 6 niveles con 3 ramas por nodo en ambos sentidos y una cadena de 2 000 activos |

El segundo proyecto sirve para comprobar que el volumen de otro proyecto no afecta y que no se ve.

```bash
psql -v proyecto=<uuid> -v otro=<uuid> -v actor=<uuid> -f semilla.sql   # unos 18 s, base de 220 MB
```

## Tiempos por consulta

20 peticiones por caso tras 3 de calentamiento, medidas en el cliente HTTP (incluye sesión, permisos y JSON).

| Caso | p50 ms | p95 ms | Resultado |
|---|---:|---:|---|
| Políticas, página 1 | 14,9 | 28,3 | 25 de 5 000 |
| Políticas, página 200 (última) | 47,7 | 96,6 | 25 |
| Políticas, búsqueda por nombre | 13,8 | 64,4 | 10 |
| Políticas, estado y categoría | 9,4 | 30,9 | 25 |
| Auditoría, página 1 | 6,5 | 16,8 | 25 de 200 000 |
| Auditoría, página 400 | 7,5 | 31,4 | 25 |
| Auditoría, filtro por acción | 5,8 | 8,0 | 25 |
| Auditoría, acción + resultado + 7 días | 6,5 | 27,6 | 25 |
| Linaje, 1 nivel | 7,8 | 55,4 | 7 nodos |
| Linaje, 3 niveles | 9,9 | 22,2 | 79 nodos |
| Linaje, 5 niveles | 13,4 | 51,6 | 200 nodos, `truncated: true` (tope) |
| Linaje en cadena, 5 niveles | 7,7 | 39,4 | 6 nodos |
| Versiones, página 1 de 300 | 6,2 | 17,5 | 25 |
| Comparar versión 1 con 300 | 7,1 | 12,6 | 3 cambios |
| Políticas de otro proyecto | 5,6 | 30,2 | 403 sin cuerpo útil (0,2 KB) |

Todas por debajo de 110 ms en p95. El linaje se recorre por niveles (una consulta por nivel, no por
activo) y se corta en 200 nodos.

## Usuarios simultáneos

Cada usuario con su propia sesión hace 40 peticiones mezcladas (políticas, búsqueda, auditoría y linaje a 3 y 5 niveles).

| Usuarios | Peticiones | Peticiones/s | p50 ms | p95 ms | p99 ms | Errores |
|---:|---:|---:|---:|---:|---:|---:|
| 1 | 40 | 77 | 11 | 27 | 31 | 0 |
| 10 | 400 | 474 | 17 | 43 | 58 | 0 |
| 25 | 1 000 | 623 | 37 | 64 | 80 | 0 |

## Planes de ejecución (peores casos)

| Consulta | Plan | Tiempo |
|---|---|---:|
| Auditoría con una acción que no existe | Recorrido secuencial paralelo de 400 000 filas | 13 ms |
| Auditoría, acción + resultado + rango | `evento_project_time_id_idx` | 0,2 ms |
| Auditoría con `OFFSET 100000` | `evento_project_time_id_idx`, lee 100 025 entradas | 18 ms |
| Políticas, texto sin coincidencias | Recorrido secuencial de 10 002 filas | 3,7 ms |
| Políticas, página 200 (solo ids) | `politica_project_idx` | 0,6 ms |
| Comprobar ciclo en la cadena de 2 000 | 2 001 consultas por `relacion_linaje_origen_idx` | ≈0,3 s en el servidor |

## Respaldo y restauración

Procedimiento probado (respaldo completo, no solo los esquemas de M3, porque `auditoria.evento` y
`versionado.version_recurso` tienen claves foráneas hacia `contexto.*`):

```bash
docker exec tic-data-postgres-1 pg_dump -U postgres -d <base> -Fc -Z 6 -f /tmp/m3.dump
docker exec tic-data-postgres-1 psql -U postgres -c "CREATE DATABASE <restaurada> OWNER data_analytics_app"
docker exec tic-data-postgres-1 pg_restore -U postgres -d <restaurada> --exit-on-error -j 4 /tmp/m3.dump
```

En Git Bash hace falta `MSYS_NO_PATHCONV=1` para que `/tmp` sea la del contenedor.

| Comprobación | Resultado |
|---|---|
| Respaldo de 220 MB | 2,7 s, archivo de 23 MB |
| Restauración con 4 procesos | 3,0 s |
| Huella md5 fila por fila de políticas, reglas, relaciones, fichas, eventos, versiones y `flyway_schema_history` | Idéntica en las 7 tablas |
| Triggers de inmutabilidad en la base restaurada | Activos: `UPDATE` y `DELETE` sobre eventos y versiones fallan con «Los registros historicos son inmutables» |
| Backend sobre la base restaurada | Flyway valida 19 migraciones (versión 63, sin migrar); login y consultas responden igual |

## Hallazgos y propuestas

Ninguno se ha cambiado en el código; se proponen para decidir en el equipo.

1. **`TRUNCATE` borra la historia (importante, tronco común).** El usuario de la aplicación
   `data_analytics_app` es dueño de las tablas y tiene `TRUNCATE`. Los triggers de inmutabilidad son
   por fila, así que `TRUNCATE auditoria.evento CASCADE` vació en una transacción (deshecha) la
   auditoría, las versiones y todas las tablas de M3. El backend nunca lo ejecuta, pero una credencial
   filtrada o un error manual sí. Propuesta: un dueño de esquema distinto del usuario de ejecución
   (Flyway con uno, la aplicación con otro sin `TRUNCATE` ni `ALTER`), y mientras tanto triggers
   `BEFORE TRUNCATE` por sentencia en una migración M3 para las tablas `gobierno.*`. Su número debe ser
   posterior a `V67`, la última de `dev`, porque Flyway corre con `outOfOrder=false` (ver `IntegracionTroncoComun.md`). Toca
   `auditoria` y `versionado`: hay que acordarlo con el tronco común.
2. **Página alta de políticas.** Las tres subconsultas de reglas se calculan también en las filas que
   descarta el `OFFSET` (5 000 veces en la página 200). Paginar los ids primero y unir las reglas
   después la dejaría como la página 1. Hoy cuesta menos de 110 ms.
3. **Comprobación de ciclos en cadenas largas.** Una consulta por nivel mientras se tiene el bloqueo
   del proyecto: en 2 000 niveles, alrededor de 0,3 s en el servidor más un viaje de red por consulta.
   Una consulta recursiva (`WITH RECURSIVE`) lo haría en un solo viaje. Hoy es aceptable.
4. **Filtro por acción de auditoría.** Sin coincidencias recorre todo el proyecto: 13 ms con 200 000
   eventos, crecerá de forma lineal. Si la auditoría pasa del millón de eventos por proyecto, conviene
   un índice `(project_id, action, occurred_at DESC, id DESC)`.
5. **Respaldos en producción.** Lo probado es un respaldo lógico manual. Falta definir con el equipo la
   frecuencia, la retención, dónde se guardan cifrados y el archivado continuo de WAL si se necesita
   recuperar a un punto en el tiempo.
