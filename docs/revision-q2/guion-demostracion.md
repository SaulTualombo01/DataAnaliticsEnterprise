# Guion de demostración de Q2

Propuesta para una revisión de 30–45 minutos, sin reunión calendarizada. Presentar
primero el alcance y después el recorrido. Usar la aplicación integrada M1 para
CSV; M0 aislado mantiene la administración con TC12 desactivado.

## Recorrido con evidencia automatizada

Desde la raíz del checkout M1, con JDK24, Maven, PostgreSQL18, npm ci previo y
Chrome/Chromium disponibles:

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-24'
$env:TIC_VERIFY_TC12='true'
python tools/verificar_tc10.py
```

El verificador prepara JAR/Vite/DB/cuentas/CSV sintéticos propios y prueba TC10,
M108 y TC12 con API real, sin interceptarla. Sus procesos se detienen al terminar;
las cuentas de prueba no quedan disponibles para una sesión manual posterior.
En M0 ejecutar tools/verificar_tc10.py sin activar TIC_VERIFY_TC12; demuestra
administración y arranque independientes, sin lectura CSV.

Para repetir las pruebas backend completas, usar tools/verificar_postgres.py en
M1 o tools/verificar_postgres_tc.py en M0. Esta revisión documental referencia
resultados previos; quien repita una ejecución debe anotar fecha, commit y salida.
No usar las credenciales de plataforma para consultar un origen empresarial.

## Presentación manual de la interfaz

Usar la configuración de desarrollo M1 ya preparada y sus guías de ejecución.
El directorio privado CSV, la base y las opciones de sesión son configuración
del operador; este paquete no las crea ni modifica. Abrir Frontend con npm run dev.
Usar dos perfiles de navegador separados, uno administrador y otro empleado.

1. En Administración crear/usar una empresa y un proyecto sintéticos. Invitar o
   activar al empleado y asignarle GESTOR_CATALOGO en ese proyecto mediante el
   flujo TC10 existente. Las dos cuentas deben ser distintas: no hay autoconcesión.
2. El empleado registra un CSV UTF8 y descubre su catálogo. Para reproducir el
   escenario de navegador ya verificado, crear un archivo con este contenido:

```csv
id,codigo,nota
1,001,TC12_DATO_SINTETICO_A
1,,invalid_boolean
```

3. Habilitar la fuente, descubrir y abrir el diccionario. Comprobar asset_id,
   metadata_version_id y campos. Mostrar que el catálogo no devuelve filas y que
   tener rol de catálogo todavía no habilita el lector de contenido.
4. El administrador entra a miembros → Acceso a contenido y concede explícitamente
   create/content/receipts para ASSET, usando el ID real recién creado y un motivo.
   El empleado usa Actualizar acceso y vuelve a abrir el activo.
5. Seleccionar campos y max_rows=1. La lectura devuelve un parcial; HTTP 201 no
   significa alcance completo. Ocultar las filas y consultar el recibo: conserva
   referencias/conteos, sin contenido. Después leer con 1000 filas para completar
   las dos filas; observar ID duplicado,001 y valor vacío sin normalización.
6. Revocar content.read. Una nueva solicitud se deniega y las filas anteriores
   se descartan al intentar otra operación. El permiso de recibos puede conservarse
   de forma independiente. Mostrar la diferencia entre conocer el catálogo y
   recibir contenido autorizado.
7. Archivar el proyecto. Impide nuevas lecturas y permite consultar el recibo
   mientras cuenta, membresías y concesión de recibos sigan vigentes.
8. Abrir las preguntas del módulo consumidor y registrar su respuesta. Si se
   necesitan CSV adicionales, captura, otro conector o reglas concretas, anotar
   el cambio solicitado y su carácter bloqueante. No convertirlo en un acuerdo implícito.

Los IDs se obtienen de la ejecución y nunca se sustituyen por UUID del ejemplo
de documentación. El CSV de dos filas solo demuestra transporte/control de acceso;
no acredita el piloto de 100 clientes y 20 pedidos, resultados de calidad ni un KPI. Los casos MISSING,
literal null y sintaxis irrecuperable tienen pruebas específicas citadas en la
matriz; no se presentan como resultados de este archivo de dos filas.

## Qué comprobar y registrar

| Momento | Resultado esperado | Referencia que conserva el revisor |
| --- | --- | --- |
| Antes de conceder contenido | Rol/catalogación sin lectura de filas | Q2-05 |
| Una fila solicitada | FAILED y scope.complete=false, con causa explícita | Q2-08 y read_id |
| Archivo completo | Dos filas, anomalías conservadas | Q2-07/Q2-10 y versión |
| Ocultar y consultar recibo | Cero celdas en GET del recibo | Q2-11 y read_id |
| Revocar contenido | Operación posterior denegada | Q2-12 y observación |
| Proyecto archivado | Nuevas lecturas bloqueadas; recibo autorizado | Q2-14 |

No guardar tokens/contraseñas, capturas de formularios secretos ni filas reales
en el acta. Registrar referencias sintéticas, resultado esperado/observado y
evidencia del consumidor. Una política de M2 sobre parciales requiere respuesta
separada de M4; un error de transporte tampoco es un indicador de calidad.
