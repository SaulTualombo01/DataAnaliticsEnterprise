# Revisión integrada de Q2

Paquete preparado por David Valencia el 21 de noviembre de 2026 para revisar
M1 y el tronco común con los consumidores M2, M3 y M4. Estado:
**PREPARADO PARA REVISIÓN DEL EQUIPO**. Las respuestas y el cierre Q2 están pendientes.

## Qué revisar primero

1. [Matriz de aceptación](matriz-aceptacion.md): 19 criterios con conducta esperada,
   límites y referencias a pruebas. Quince tienen evidencia local del proveedor,
   tres requieren validación del consumidor y uno un acuerdo sobre capturas.
2. [Guion de demostración](guion-demostracion.md): recorrido compartido y cómo
   repetirlo con infraestructura temporal propia o presentarlo manualmente.
3. [Preguntas por módulo](preguntas-equipo.md): Q01–Q11, con contexto vigente.
4. Completar una copia de respuesta-M2/M3/M4.template.json, o el cuestionario Word
   distribuido en TIC/Desarrollo/Entregables/Revision_Q2_2026-11-21. Una respuesta por módulo.
5. Registrar acuerdos en [acta de revisión](acta.template.md) después de recibir
   las respuestas. Una plantilla vacía no acredita aprobación ni ejecución del consumidor.

## Base técnica que se presenta

| Artefacto | Commit funcional | TC12 | Última verificación local del 21 de noviembre |
| --- | --- | --- | --- |
| M0 aislado | f509355 | Desactivado; arranque y administración independientes | 176 backend,27 frontend,1 recorrido con API real |
| M1 integrado | f0d4848 | CSV live, concesiones explícitas y recibos persistentes sin filas | 360 backend,43 frontend,3 recorridos con API real |

Las 46 unitarias de M0 y las 102 de M1 están incluidas en sus 176 y 360 pruebas, respectivamente. Los perfiles
no se suman para dar una cifra global. [Evidencia base](evidencia-base.json)
registra esos resultados previos; preparar este paquete no vuelve a ejecutar
las suites. Los commits posteriores que añaden estos documentos mantienen como
referencia funcional la base f0d4848 y deben distinguirse de cambios del programa.

TC13 y raw_cells_v1 usan versión1.0.0, adoptada técnicamente por David.
El consumo por M2/M4 y la revisión M3 deben documentarse por sus responsables.
El antecedente M2/M3 del 28/10 es provisional; sus propuestas no ratifican por sí
solas los contratos actuales. Capturas y siete días de retención del mock siguen
sin implementación/política productiva acordada.

## Responsabilidades de revisión propuestas

- David presenta M1/TC13, referencias, errores y evidencia técnica; consolida
  observaciones sin resolver unilateralmente necesidades de otros consumidores.
- Saúl revisa M2: entrada cruda, parciales/vacíos, reglas/oráculo y necesidad de
  captura para el piloto. El escenario100 clientes/20 pedidos no se da por ejecutado.
- Claudio revisa M3: referencia de evidencia, acceso histórico, propiedad de
  responsable/clasificación y política de conservación junto a David.
- Marcelo revisa M4: primer caso analítico, conector/columnas mínimos, tratamiento
  de parciales/vacíos y necesidad de reproducir la entrada. No se le imponen KPIs.

Este reparto organiza la revisión; no establece nuevas horas ni fechas de entrega
en nombre del equipo. El cronograma revisado el 18/11 sitúa Q2 del 12 al 25/11;
este paquete no modifica Excel ni programa una reunión.

## Cómo devolver una respuesta

Usar Word o JSON como respuesta principal y conservar Qxx/Q2-xx. Si se envían ambos,
indicar cuál prevalece para evitar decisiones duplicadas. En JSON conservar
baseline_m1 y los identificadores, completar reviewer/reviewed_at y anotar la
evidencia propia de cada criterio revisado. Usar datos sintéticos y referencias
de prueba; no incluir contraseñas, tokens, cookies o filas empresariales reales.

Decisiones por criterio: PENDIENTE, ACEPTO, ACEPTO_CON_OBSERVACIONES,
REQUIERE_CAMBIOS o NO_APLICA. NO_APLICA necesita justificación. Una aceptación
con observaciones solo permite cerrar si estas no son bloqueantes y el alcance
queda documentado. Las fechas/responsables de bloqueos son propuestas hasta
que la persona correspondiente los acepte.

[respuesta.schema.json](respuesta.schema.json) valida la estructura de los JSON;
las plantillas se entregan PENDIENTE, con autor/fecha de revisión vacíos. Un JSON
válido no demuestra que el módulo se integró o que el equipo aprobó Q2.

## Condiciones de cierre propuestas para el equipo

- Referencia de código/contrato y alcance del entregable identificados.
- Demostración y evidencias revisadas, con incidencias técnicas registradas.
- Cada consumidor responde si la entrada satisface su primer escenario y aporta
  evidencia de consumo real, o registra el bloqueo concreto para integrarse.
- Resolver expresamente si capture/repetibilidad es indispensable para Q2.
  Si lo es, registrar desarrollo pendiente o un cambio de alcance aceptado.
- Registrar la decisión de los revisores sobre sus criterios y los pendientes
  con responsables y fechas aceptados. David consolida el acta con referencias.

Estado actual del cierre: **PENDIENTE**. Las pruebas locales no certifican el
piloto M2, un evaluador M3 ni KPIs de negocio M4. La siguiente implementación
dependerá del bloqueo/prioridad confirmado; este paquete no aprueba construir
capturas, ampliar conectores o cambiar políticas en nombre de los compañeros.

## Fuentes y vigencia

Guías: [TC12](../contratos/TC12.md), [TC13](../contratos/tc13/TC13.md),
[conciliación M0/M1](../Conciliacion_TC12_M0_M1.md),
[interfaces M1](../contratos/m1/InterfazFuentes.md) y contratos de catálogo/CSV/conexión.
Cada referencia de prueba de la matriz se cotejó con un resultado JUnit aprobado
de la ejecución local integrada del 21/11. Las evidencias completas permanecen en
Documents/Codex/2026-11-21/conciliacion-tc12; el paquete distribuible contiene
resúmenes, no esas trazas ni datos de las respuestas HTTP.

Antecedente: Consenso_provisional.md del 28/10 en el contexto TIC. Las decisiones
posteriores registradas en TC12/TC13 prevalecen para describir la implementación;
la aceptación externa sigue abierta. No se modificó la carpeta compartida OneDrive.
