# Integración M1 + TC13 sobre main: migraciones V64–V67

Rama `integracion/m1-tc13`, creada desde `origin/main` (`41fda74`, base en V63) el 13/12/2026.
Sustituye a las ramas remotas `modulo1_catalogo` y `modulo0_troncoComun`, que usan la
numeración anterior (V2/V9/V10) y **no deben fusionarse**.

## Modelo TC13 (opción C, aceptada por M3 el 11/12/2026)

- Almacenamiento: tablas `lectura.*` de `V9__tc13_lecturas_y_capturas.sql` (ya en main).
- Servicio: `LecturasApi`, concesiones de contenido y auditoría de M0/M1.
- El esquema `lecturas` de M0/M1 y `db/migration-lecturas` desaparecen.

## Migraciones reservadas

| Versión | Archivo | Contenido |
| --- | --- | --- |
| V64 | `V64__catalogo_m1.sql` | Catálogo M1 (antes `V2__catalogo_m1.sql`, mismo contenido). |
| V65 | `V65__archivos_csv_catalogo.sql` | Archivos CSV del catálogo (antes `V9__archivos_csv_catalogo.sql`, mismo contenido). |
| V66 | `V66__tc13_permisos_y_concesiones.sql` | 5 permisos `tc13.*` sin asignar a roles, `activo_source_project_uniq` y `autorizacion.concesion_contenido` con su trigger de historial (antigua V10 sin el esquema `lecturas`). |
| V67 | `V67__tc13_recibo_referencias_e_inmutabilidad.sql` | `lectura.recibo.version_resource_type`; FK a `catalogo.activo` y a `versionado.version_recurso` (NOT VALID + VALIDATE) con índices; bloqueo de DELETE en `lectura.recibo` y `lectura.captura`. |

**V64–V67 quedan reservadas para M1/TC13.** Las migraciones nuevas de otros módulos usan V68 en adelante.

- Solo `lectura.captura_bloque` admite DELETE: la retención borra el contenido y conserva la ficha de captura.
- TRUNCATE no se bloquea, igual que en `auditoria.evento`.
- `ConfiguracionMigraciones` rechaza, sin tocar su historial, las bases que tengan aplicados `V2__catalogo_m1.sql`, `V9__archivos_csv_catalogo.sql` o `V10__lecturas_csv_y_concesiones_explicitas.sql`. Esas bases de laboratorio M1 se recrean.

## Comportamiento TC13 en esta rama

- Recibos en columnas de `lectura.recibo`. `observed_at` se guarda con precisión de microsegundos. La auditoría `tc13.read.create` registra `organization_id` y `resource_type='lectura.recibo'`.
- Tope (decisión D1, 12/12/2026): `tic.reads.max-receipts-per-project` (1000 por defecto) cuenta solo los recibos de las últimas 24 h. Los recibos no se borran.
- `CatalogoApi.existeActivo(proyecto, activo)`: comprobación de servidor a servidor, sin permiso M1 ni identidad, que no devuelve metadatos. Es para el adaptador M3; cada consumidor aplica su propia autorización.
- `mode=capture` responde 503, y `tc13.captures.create` y `tc13.captures.content.read` siguen con `available=false`. Las capturas llegan en TC-17 con la decisión D2 (cifrado), que sigue pendiente.

## Conteo de permisos

Tras V67, una base nueva tiene **104 permisos**, medidos el 14/12/2026:

| Prefijo | Permisos | Origen |
| --- | --- | --- |
| `tc.*` | 57 | Tronco común (V1–V8) |
| `m1.*` | 20 | Tronco común (V1_1) |
| `m4.*` | 1 | V8 (`m4.kpis.evaluate`) |
| `tc13.*` | 5 | V66; los 2 `tc13.captures.*` siguen con `available=false` |
| `m2.*` | 7 | M2 (V60–V62) |
| `m3.*` | 14 | M3 (V34) |

Sin `m2.*` ni `m3.*` quedan 83 (78 + 5), que es la cifra que verifica `TroncoComunPostgresTests`.

## Verificar

```powershell
python tools/verificar_postgres.py
```

Usa PostgreSQL 18 temporal con `max_connections=300`. Ejecuta la suite backend completa, incluidas una base vacía → V67 y una base con datos en V63 → V67, y comprueba que el JAR arranca.
