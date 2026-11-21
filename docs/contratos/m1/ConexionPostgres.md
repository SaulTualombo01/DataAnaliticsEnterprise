# M1-06 — Conexión PostgreSQL y credenciales protegidas

20 de noviembre de2026. Contrato implementado1.0.0: conexion.openapi.json,
conexion.schema.json y conexion.examples.json. Fachada Java:
org.dataanaliticsent.Catalogo.ConexionFuentesApi. TC-11 mantiene su API Java interna;
M1 publica una entrada de material y estados seguros, sin exponer el servicio de bóveda.

## Operaciones

Prefijo: /api/v1/projects/{project_id}/sources/{source_id}.

| Método/ruta | Permiso | Comportamiento |
| --- | --- | --- |
| GET /credentials | m1.sources.read | Estado, revisiones y presencia; nunca material ni UUID de referencia |
| PUT /credentials | m1.sources.credentials.write | Registra/reemplaza material explícito y vincula la referencia en una transacción |
| POST /credentials/deactivations | m1.sources.credentials.write | Deshabilita la referencia y aumenta la revisión de fuente |
| POST /credentials/retirements | m1.sources.credentials.write | Retira la referencia, elimina ciphertext/nonce/key_id y conserva historial |
| POST /connection-tests | m1.sources.connection.test | Prueba real con SELECT1 en conexión de solo lectura |

Todas exigen sesión; escrituras exigen CSRF. Guardar material exige HTTPS.
La excepción HTTP requiere TIC_SECRETS_ALLOW_LOCAL_INSECURE=true y dirección
remota real de loopback; no se acepta X-Forwarded-Proto como autorización libre.
Esa excepción es solo de laboratorio y no configura confianza en proxies productivos.

Los permisos son independientes: escribir material no implica leer su estado;
probar no implica modificarlo. Se conserva RBAC por proyecto/SOURCE, sin herencia
funcional de administradores. Las escrituras/pruebas se deniegan en archivo y tras
revocación; la lectura de estados sigue permitida en archivo según el permiso existente.

## Flujo

1. Registrar la fuente PostgreSQL mediante M1-05: disabled y revisión0.
2. PUT /credentials con expected_revision de la fuente, expected_credential_revision
   null, username, password y reason. Devuelve source_revision1 y credential_revision1.
3. Activar la fuente mediante M1-05 con su nueva revisión. El ejemplo pasa a revisión2.
4. POST /connection-tests con expected_revision2. No requiere ni acepta material,
   destino, URL, opciones JDBC, actor o ID de referencia enviados por el cliente.

Ejemplo de alta de material, con valores exclusivamente sintéticos:

```json
{
  "expected_revision": 0,
  "expected_credential_revision": null,
  "username": "lector_ejemplo",
  "password": "valor-sintetico-solo-ejemplo",
  "reason": "Registrar material explícito"
}
```

Para reemplazar, enviar ambas revisiones vigentes y nuevo material completo.
La referencia conserva su identidad; una referencia DISABLED vuelve a ACTIVE
únicamente con reemplazo explícito. Retirar es terminal: para configurar material
nuevo después, usar expected_credential_revision:null; se genera otra identidad
y se conserva la fila retirada. Si ya existe otra referencia vigente, hay conflicto.

Las modificaciones aumentan la revisión de fuente, incluso si el UUID vinculado
no cambia. Esto permite descartar descubrimientos/pruebas iniciados con otra
configuración. Una revisión obsoleta no reemplaza ni crea material huérfano.
Retirar la fuente M1 no elimina automáticamente el material; sí impide usarlo.
La retirada explícita de credenciales permite eliminar el contenido cifrado cuando
el proyecto autoriza la operación. No hay borrado de filas históricas ni auditoría.

## Destino y transporte

El proveedor real ProveedorFuentesSecretosCatalogo obtiene proyecto, fuente,
destino y estados desde M1. La conexión usa el UUID de credential_ref asociado
en servidor y exige la referencia ACTIVE de esa fuente/proyecto/destino exactos.
No acepta referencias arbitrarias por HTTP ni usa TIC_SOURCE_* como fallback.

La configuración de fuente admite sslmode opcional: omitido significa verify-full.
disable solo se admite con opt-in local para localhost/127.0.0.1. No se admiten
prefer, require o verify-ca como degradación de seguridad del conector.
Esta ampliación opcional actualiza el contrato de metadatos a fuentes1.1.0;
las lecturas de activos/campos permanecen en1.0.0.

El operador debe autorizar una lista exacta de host, puerto, base y TLS:

```properties
TIC_CATALOGO_POSTGRES_ALLOWED_TARGETS=[{"host":"db.empresa.local","port":5432,"database":"ventas","sslmode":"verify-full"}]
TIC_CATALOGO_POSTGRES_MAX_CONNECTIONS=4
```

En el .env del backend se usa sintaxis Java Properties: JSON en una línea sin
comillas adicionales alrededor del arreglo. Máximo50 destinos; lista vacía deniega
todo acceso externo y permite que el resto del backend arranque. El destino de
la base de plataforma se rechaza cuando coincide la tupla del datasource.
No hay comodines ni resolución de alias de la plataforma para ampliar esa protección.

Los nombres DNS autorizados deben ser controlados por el operador. La lista no
es un mecanismo de fijación de IP frente a DNS mutable ni sustituye reglas de
salida de red. La verificación de certificado/nombre sigue siendo obligatoria.
No se hacen sondeos ni se aceptan propiedades socketFactory/sslfactory desde HTTP.

CA del origen, opcional, proporcionada únicamente por configuración del servidor:

```properties
TIC_CATALOGO_POSTGRES_SSL_ROOT_CERT=C:/certificados/ca-origen.crt
```

Sin esa variable se conserva la ubicación de CA predeterminada del driver. El
certificado debe corresponder al host autorizado; para direcciones IP debe cubrir
esa IP. La configuración y semántica de verify-full se basan en la
[documentación SSL de pgJDBC](https://jdbc.postgresql.org/documentation/ssl/).
El cliente HTTP no puede elegir rutas de certificados.

## Claves y almacenamiento

Configurar las claves externas de TC-11 antes de guardar material:
TIC_SECRETS_KEY_IDS, TIC_SECRETS_ACTIVE_KEY_ID y TIC_SECRETS_KEY_<ID_EN_MAYUSCULAS>.
Conservarlas entre reinicios y custodiar las anteriores para recifrado/recuperación;
no generar una clave nueva sobre registros existentes. Consultar [TC11.md](../TC11.md).
Esta entrega no crea claves maestras reales, no copia passwords de entorno y no
modifica automáticamente el .env del usuario.

AES-256-GCM, AAD, revisiones y recuperación por callback pertenecen a TC-11.
M1 guarda solo el UUID textual en catalogo.fuente. Los eventos de vínculo no guardan
usuario, contraseña, motivo libre, destino ni material; comparten correlación con
TC-11. Un fallo de auditoría del vínculo revierte referencia, evento y puntero juntos.
No se agregan tablas ni migraciones; se mantienen los12SQL históricos.

Las solicitudes son JSON exacto, sin duplicados/coerción y hasta32KiB. Username
admite1..256 y password1..4096 unidades UTF-16 según TC-11. Las respuestas nunca
incluyen username, password, ciphertext, nonce, key_id ni credential_ref.
Los buffers propios se limpian al terminar. JSON/JDBC pueden crear Strings que
Java no permite borrar de forma determinista; no se promete borrado total de memoria.

## Prueba de conexión y descubrimiento

La conexión externa se abre fuera de la transacción de plataforma. Se cierra antes
de confirmar el resultado/auditoría M1; no se mantienen bloqueos SQL durante I/O.
La conexión usa transacción de solo lectura. El descubrimiento mantiene sus consultas
de pg_catalog, límites y aislamiento; no incorpora ingesta de filas empresariales.
Los consumidores Java deben finalizar sus escrituras antes de llamar al conector:
suspender una transacción externa no libera los bloqueos que ya hubiese adquirido.
El flujo HTTP separa guardar credenciales y probar en solicitudes distintas.

Valores por defecto: conexión/login5s, lectura socket15s, consulta10s y presupuesto
de consultas de descubrimiento60s. El SELECT1 de prueba limita su consulta a5s.
Las propiedades se configuran por conexión, sin mutar DriverManager global.
Máximo4 conexiones simultáneas por instancia, configurable1..16; saturar devuelve
503 BUSY sin cola. DNS/SO y el presupuesto de conexión se rigen además por el driver;
no se afirma un límite duro global de60s que incluya DNS/arranque/TLS y todas las etapas.
Consultar [propiedades de pgJDBC](https://jdbc.postgresql.org/documentation/use/).

La referencia y sus permisos se comprueban antes y después del callback. M1 verifica
que la fuente no haya cambiado y vuelve a autorizar antes de registrar el resultado.
Una revocación/cambio detectado descarta el resultado; no deshace una conexión ya
iniciada. Los cambios SQL externos o código malicioso del mismo proceso quedan fuera
de esta coordinación de aplicación.

Una prueba ejecutada devuelve HTTP200 con code: success, authentication_failed,
origin_unavailable o timeout, más fecha/duración/revisión. Success solo verifica
autenticación/accesibilidad de PostgreSQL; no certifica calidad ni permisos sobre
todas las tablas. Los mensajes del driver/SQL nunca se devuelven.

Precondiciones fallidas no simulan una prueba: fuente deshabilitada o sin material
devuelve409; destino no autorizado422; ausencia/fallo del cifrado503; falta de
permiso403/404, falta de sesión401 o CSRF403. Revisión obsoleta409. Formato/tamaño/
JSON inválido devuelve415/413/422; HTTP de material sin excepción local403.
Errores de infraestructura también son seguros; un 409 CREDENTIALS_UNAVAILABLE
puede requerir revisar la referencia con el operador. Cache-Control:no-store y
request_id se conservan en todos los envelopes.

## Referencias anteriores y despliegue

Los alias antiguos de entorno se conservan en la base sin reinterpretarse.
GET /credentials devuelve needs_configuration si no hay UUID válido. Para migrar,
el responsable autorizado ingresa material explícito y usa la revisión actual;
el nuevo UUID se vincula de forma atómica y auditada. No existe migración automática
de secretos ni un modo que continúe usando la contraseña anterior si TC-11 falla.

Los valores nuevos deben configurarse también en el proceso/contenedor de backend.
El Compose básico no carga las claves nuevas automáticamente: suministrarlas por
configtree/secretos o entorno protegido del despliegue, junto con destinos y CA.
La base M1 sigue en5435/tic-catalogo, separada de M0/5434. La plantilla .env.example
de M1 se corrigió a5435; el archivo privado existente se mantiene intacto.

Verificación reproducible: python tools/verificar_postgres.py y
python tools/validar_contratos.py. El verificador usa claves generadas solo para su
proceso y bases/orígenes/puerto reservado propios; detiene sus procesos al terminar.
Se prueban conexión y descubrimiento cifrados reales, credencial incorrecta,
rotación/retirada, rollback, revocación, fuente modificada durante I/O, TLS sin
degradación, timeout real, límite de concurrencia y transporte HTTP/HTTPS.

Las pantallas siguen en M1-08. TC13 continúa como contrato/mock; este incremento
solo conecta para SELECT1 y metadatos PostgreSQL. Siguiente: M1-07, CSV, según las
dependencias con repositorio/archivos y la lectura real TC13.
