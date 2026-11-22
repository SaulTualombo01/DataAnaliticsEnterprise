# Preguntas para la revisión de Q2

Cada módulo responde sus tres preguntas y Q10/Q11. Los antecedentes informan el diseño; ninguna pregunta se entrega respondida.

## Q01 Representación de entrada

Revisión propuesta: M2.

El CSV conserva vacíos como VALUE con texto vacío, literal null como texto y ausencias como MISSING. Los tipos inferidos no corrigen los valores.

¿Tu consumidor acepta este mapeo? Indica si necesita otra convención de nulos o incidencias y el ejemplo concreto que la justifica.

Respuesta: PENDIENTE.

## Q02 Evaluación de parciales y vacíos

Revisión propuesta: M2.

La propuesta M2 previa evita indicadores finales sobre parciales; un vacío válido no implica calidad aprobada.

¿Cómo representará M2 una entrada parcial, vacía o con total desconocido? Define qué resultado se puede guardar y cuál se debe bloquear.

Respuesta: PENDIENTE.

## Q03 Piloto y repetibilidad

Revisión propuesta: M2.

TC12 implementa live y recibos sin filas. No hay captura persistente ni una versión atómica de dos CSV. row_number no identifica una entidad entre lecturas.

¿Puedes integrar un primer caso con live? Si exiges captura o relaciones entre archivos para Q2, especifica el bloqueo, archivos/oráculo disponibles y referencias de reglas necesarias.

Respuesta: PENDIENTE.

## Q04 Trazabilidad y acceso histórico

Revisión propuesta: M3.

Los recibos guardan referencias/conteos, sin celdas; consultar historia exige permisos y participación vigentes.

¿Son suficientes estas referencias para tu primer flujo? Indica quién debe consultar qué historial y qué debe ocurrir tras revocar una membresía o un rol.

Respuesta: PENDIENTE.

## Q05 Responsable clasificación y evidencia

Revisión propuesta: M3.

created_by no es propietario de negocio y tags no son clasificación formal. Ausencia comprobada y falta de evidencia pueden requerir resultados distintos.

Define fuente de verdad y propietario de responsable/clasificación. Para una política de responsable obligatorio, diferencia ausencia comprobada de imposibilidad de verificar.

Respuesta: PENDIENTE.

## Q06 Política de conservación de capturas

Revisión propuesta: M3.

Las capturas no están implementadas. Siete días fue una propuesta del piloto/mock, sin política productiva ratificada.

¿Qué debe conservarse, durante cuánto tiempo y con qué acceso/cifrado? Indica vencimiento, borrado, respaldo y si esto bloquea el alcance Q2 propuesto.

Respuesta: PENDIENTE.

## Q07 Primer caso de consumo

Revisión propuesta: M4.

El perfil real entrega contenido CSV live y metadatos de catálogo. No entrega todavía filas PostgreSQL/JSON/REST.

Define el primer caso analítico, sus campos y conector mínimo. ¿Puede comenzar con live CSV? Si requiere otra entrada, explica el bloqueo sin asumir rutas aún inexistentes.

Respuesta: PENDIENTE.

## Q08 Parciales vacíos y población

Revisión propuesta: M4.

HTTP 201 crea recibo; un parcial usa FAILED. La cobertura técnica no representa un KPI de negocio ni la calidad de la población.

¿Cuándo bloquearás, etiquetarás o permitirás un resultado preliminar con entrada parcial o vacía? Define el denominador si el total poblacional no es conocido.

Respuesta: PENDIENTE.

## Q09 Referencias y permisos

Revisión propuesta: M4.

Crear, recibir contenido y consultar recibos son capacidades independientes por SOURCE/ASSET. live no conserva filas.

¿Qué referencias necesita guardar tu resultado y qué operaciones debe pedir tu usuario? Indica si necesitas reproducir exactamente la entrada y por qué.

Respuesta: PENDIENTE.

## Q10 Límites y evidencia de capacidad

Revisión propuesta: TODOS.

Topes actuales: 100 campos, 10000 filas, 10 MiB de records y presupuesto cooperativo de 60000 ms; dos lecturas simultáneas. No son un SLA medido.

¿Estos topes permiten tu primer escenario? Aporta volumen/columnas/tiempo esperado y distingue necesidad de negocio de una medición real.

Respuesta: PENDIENTE.

## Q11 Decisión de revisión

Revisión propuesta: TODOS.

El código del proveedor pasó pruebas locales. La aceptación de tu consumidor y el cierre de Q2 siguen pendientes.

Indica qué criterios revisaste, evidencia propia, decisión y bloqueos. Propón responsable y fecha para resolver cada bloqueo sin comprometer a otra persona.

Respuesta: PENDIENTE.
