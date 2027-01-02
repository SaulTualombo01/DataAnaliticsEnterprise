# M1-08 — Interfaces de fuentes y catálogo

21 de noviembre de 2026. Interfaces reales implementadas en la rama M1 sobre
el contenedor compartido de TC-10. [TC-12](../TC12.md) ya cubre la dependencia
de lectura CSV real del componente TC13 y su criterio integrado se probó con API
real. La aceptación del equipo queda pendiente; no se declara Q2 cerrado.

## Uso

Arrancar el backend y su base M1 dedicada, con la configuración existente.
Desde Frontend ejecutar npm ci (primera instalación) y npm run dev.
El proxy /api usa http://127.0.0.1:8080 por defecto; API_PROXY_TARGET permite
apuntar a otro backend local. Ingresar con una cuenta activa y seleccionar un
proyecto. M1 → Catálogo muestra las fuentes permitidas y el lector del diccionario.
El modo npm run dev:demo conserva la demostración Q1; no simula estas escrituras.

La cuenta necesita permisos funcionales y alcances vigentes. Administrar una empresa
o el sistema no concede acceso automático a los orígenes. La rama M0 sola no
incorpora estos formularios: esta entrega se integra únicamente en modulo1_catalogo.

## Funciones

- Listar fuentes autorizadas con búsqueda, estado y paginación del servidor.
- Registrar PostgreSQL sin material secreto; registrar CSV tras una carga explícita
  al repositorio del mismo proyecto. Se conserva la referencia del archivo recibido.
- Consultar nombre, destino, estado y revisión; editar con motivo y revisión esperada.
  CSV conserva el archivo. El destino PostgreSQL solo cambia en estado deshabilitado
  si el servidor confirma que no tiene credenciales/activos/descubrimientos vinculados.
- Habilitar, deshabilitar y retirar lógicamente mediante confirmación con motivo.
  Habilitar no equivale a conexión probada; retirar conserva historia y es definitivo.
- Consultar el estado del acceso PostgreSQL, ingresar/reemplazar material completo,
  deshabilitarlo y retirarlo mediante TC-11. No se recupera material anterior.
- Probar PostgreSQL y distinguir éxito, rechazo de credenciales, indisponibilidad y timeout.
- Registrar y descubrir JSON (M1-10) indicando la ruta de la colección, validada al
  escribir; los errores explican qué estructura no se admite. Véase [Json.md](Json.md).
- Descubrir CSV, JSON, PostgreSQL y MySQL y abrir los activos devueltos en el diccionario real.
  El lector CSV muestra el tipo lógico inferido en lugar de csv:text. En JSON muestra
  el tipo lógico, y el detalle observado en arreglos y campos mixtos.
- Consultar en el diccionario la versión con su fecha, la procedencia, las claves, los
  sinónimos y las descripciones (M1-12). Lo que no se conoce aparece como "No determinado",
  y en CSV y JSON se avisa de que los tipos y nulos se dedujeron de los datos. Véase
  [CatalogoHttp.md](../CatalogoHttp.md).
- Mantener el acceso manual por identificador a activos ya conocidos.

Solo se muestran acciones concedidas para el proyecto/fuente. SOURCE no asciende
a PROJECT ni ASSET a SOURCE; un proyecto archivado conserva las lecturas permitidas
y oculta las escrituras. El servidor reautoriza cada operación. El formulario se
desmonta y sus consultas se cancelan al cambiar contexto/sesión o actualizar accesos;
una respuesta tardía no se mezcla con otro proyecto.

Las pantallas de gestión requieren leer la fuente para obtener su estado/revisión.
Un permiso de escritura aislado no concede esa lectura ni fuerza a la interfaz a
inventar revisiones. Se puede registrar con create sin read; el recibo conserva
el identificador, pero el detalle exige una asignación de lectura posterior.

## Seguridad y errores

Se reutiliza el transporte de mismo origen con TICSESSION, Cache-Control:no-store,
correlación y CSRF nuevo antes de escribir. La carga manda File como cuerpo text/csv,
sin multipart, rutas del equipo, SQL o credenciales en URL. Las nuevas operaciones
M1 tienen un timeout de cliente de 75 segundos, sin reintentos automáticos; esto
no define un SLA ni detiene necesariamente un procesamiento ya iniciado en servidor.

Usuario y contraseña de origen son controles no persistidos en estado React,
localStorage, sessionStorage o logs. Se vacían antes de enviar y al cerrar/desmontar,
también ante un fallo. El navegador y JavaScript pueden conservar strings/buffers:
no se promete borrado total de memoria ni control sobre un gestor externo de contraseñas.
HTTPS es obligatorio para material remoto; HTTP local solo funciona con la excepción
explícita de laboratorio del backend. Las claves maestras TC-11 nunca se ingresan aquí.

Un 409 conserva la propuesta no secreta y exige refrescar referencias antes de
confirmar otra vez. En edición, refrescar toma la configuración actual del servidor
y conserva nombre/motivo propuestos para revisión. En credenciales se exige volver
a ingresarlas. Una respuesta de otro proyecto/recurso o con revisiones no representables
se rechaza; no se cambia a datos mock cuando falla la API real.

Los errores usan mensajes seguros y referencia de correlación, sin mostrar mensajes
SQL/parser. Una carga CSV y el registro de su fuente son operaciones separadas:
cancelar después de cargar conserva el archivo/manifiesto; no hay limpieza automática.
Cuotas, integridad, muestreo y retención conservan las reglas de [Csv.md](Csv.md).

## Adaptador HTTP PostgreSQL

La interfaz Java ya existente obtiene una entrada adicional con revisión opcional
para los consumidores Java previos. HTTP exige expected_revision:

POST /api/v1/projects/{project_id}/sources/{source_id}/postgres-discoveries

```json
{"expected_revision":2,"schemas":["public"]}
```

Sesión/CSRF, m1.discovery.execute y alcance de fuente; JSON exacto hasta 16 KiB;
1..10 esquemas distintos y sin esquemas de sistema. Sin actor, URL, SQL ni material.
El backend compara revisión antes de abrir el origen, extrae metadatos con TC-11,
cierra la conexión y publica bajo el bloqueo administrativo compartido. Reautoriza
y compara el snapshot de fuente. No mantiene ese bloqueo durante I/O externo.

HTTP 201 devuelve tablas, asset_id y metadata_version_id; no filas empresariales.
data.request_id identifica la operación del servicio Java; meta.request_id es la
correlación HTTP. No es un recibo persistente consultable equivalente al CSV/TC13.
Repetir sobre un alcance PostgreSQL ya registrado devuelve 409: la reconciliación
estructural/versionado posterior mantiene su incremento previsto, sin sobrescribir historia.

Contratos 1.0.0: postgres-discovery.openapi.json, postgres-discovery.schema.json y
postgres-discovery.examples.json. En M1-08 se conservaron fuentes 1.2.0 y
catálogo/conexión/CSV 1.0.0; el catálogo es 1.1.0 desde M1-12. No cambia la implementación de TC-11, el POM, los 13 SQL ni las claves reales.

## Verificación y límites

Pruebas de componentes/transporte: npm test. Compilaciones real/demo: npm run build
y npm run build:demo. Navegación compartida con API simulada: npm run test:e2e.
Recorrido real aislado (JDK24, Node, PostgreSQL18, Maven y Chromium disponibles):

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-24'
$env:TIC_VERIFY_M108='true'
python tools/verificar_tc10.py
```

El verificador arranca su propio PostgreSQL/JAR/Vite, crea cuentas/archivos/origen
sintéticos y claves efímeras en proceso. No intercepta la API y detiene sus procesos.
Sin TIC_VERIFY_M108, el recorrido M1 se omite expresamente y se conserva TC-10.
El recorrido M1 prueba CSV, conexión PostgreSQL real, diccionario, edición, retiro
de credenciales, vista móvil/Escape y archivo de proyecto. También comprueba sesión,
CSRF, rol administrativo sin permisos funcionales, revisión y conflicto del nuevo endpoint.
Las capturas solo se toman con formularios de credenciales cerrados; no se guardan traces.

La lista de destinos, claves TC-11, CA y directorio CSV siguen siendo configuración
del operador. No se habilitan automáticamente en el entorno real. Las pruebas
PostgreSQL de navegador usan solo loopback sin TLS con opt-in; no acreditan despliegue
productivo, certificado remoto, auditoría manual de lector de pantalla ni aceptación del equipo.

TC-12 añade lectura CSV real acotada y recibos consultables con autorización de
contenido independiente; su UI se integra en el diccionario sin añadir filas a
la API de metadatos. El recorrido TIC_VERIFY_TC12 incluye el criterio integrado
CSV de M1-08. Quedan revisión del equipo e integración del código común con M0.
