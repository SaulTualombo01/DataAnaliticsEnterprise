# Matriz de aceptación de Q2

Base técnica del 21 de noviembre de 2026. Todos los estados de revisión del consumidor están PENDIENTE.

| ID | Criterio | Estado técnico | Revisión propuesta |
| --- | --- | --- | --- |
| Q2-01 | Identidad y sesión compartida | VERIFICADO_LOCAL | M2, M3, M4 |
| Q2-02 | Administración de fuentes | VERIFICADO_LOCAL | M2, M3, M4 |
| Q2-03 | Credenciales y conexión PostgreSQL | VERIFICADO_LOCAL | M2, M3, M4 |
| Q2-04 | Catálogo y versión CSV | VERIFICADO_LOCAL | M2, M3, M4 |
| Q2-05 | Autorización explícita de contenido | VERIFICADO_LOCAL | M2, M3, M4 |
| Q2-06 | Proyecto empresa y alcance | VERIFICADO_LOCAL | M2, M3, M4 |
| Q2-07 | Representación de valores CSV | VERIFICADO_LOCAL | M2, M4 |
| Q2-08 | Completo parcial y HTTP 201 | VERIFICADO_LOCAL | M2, M3, M4 |
| Q2-09 | Vacío y cobertura desconocida | VERIFICADO_LOCAL | M2, M4 |
| Q2-10 | Proyección y referencias de versión | VERIFICADO_LOCAL | M2, M3, M4 |
| Q2-11 | Recibo sin filas y auditoría atómica | VERIFICADO_LOCAL | M2, M3, M4 |
| Q2-12 | Revocación y cambio durante la lectura | VERIFICADO_LOCAL | M2, M3, M4 |
| Q2-13 | Integridad y fallo de origen | VERIFICADO_LOCAL | M2, M3, M4 |
| Q2-14 | Lectura histórica autorizada | VERIFICADO_LOCAL | M2, M3, M4 |
| Q2-15 | Concurrencia y perfiles de desarrollo | VERIFICADO_LOCAL | M2, M3, M4 |
| Q2-16 | Consumo y piloto real de M2 | PENDIENTE_CONSUMIDOR | M2 |
| Q2-17 | Gobierno y responsables de negocio | PENDIENTE_CONSUMIDOR | M3 |
| Q2-18 | Consumo analítico de M4 | PENDIENTE_CONSUMIDOR | M4 |
| Q2-19 | Capturas y reproducción exacta | DIFERIDO_POR_ACORDAR | M2, M3, M4 |

## Q2-01 Identidad y sesión compartida

Sesión del servidor y CSRF; el cliente no elige actor. No se necesita un segundo inicio de sesión por módulo.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

- Evidencia local previa: [AutenticacionHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/identidad/AutenticacionHttpPostgresTests.java) → loginUsaCookieHttpOnlyYRenuevaLaSesionSinAceptarIdentidadDelCliente.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → sesionCsrfJsonEstrictoYCapturasAunNoDisponibles.

## Q2-02 Administración de fuentes

Alta deshabilitada, revisión explícita y ciclo de vida conservando identidad e historial.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

- Evidencia local previa: [FuentesHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/Catalogo/FuentesHttpPostgresTests.java) → estadosConservanIdentidadYRetiroEsTerminalIdempotente.

- Evidencia local previa: [FuentesHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/Catalogo/FuentesHttpPostgresTests.java) → editarUsaRevisionYConfigSoloAntesDeUsoEnEstadoDeshabilitado.

## Q2-03 Credenciales y conexión PostgreSQL

TC11 protege las credenciales; conexión y descubrimiento consultan metadatos sin devolver material secreto.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

El laboratorio no acredita certificados remotos, rendimiento productivo ni lectura de filas PostgreSQL por TC13.

- Evidencia local previa: [ConexionFuentesHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/Catalogo/ConexionFuentesHttpPostgresTests.java) → guardaCifradoYNoFiltraMaterialEnRespuestasConfiguracionNiAuditoria.

- Evidencia local previa: [ConexionFuentesHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/Catalogo/ConexionFuentesHttpPostgresTests.java) → pruebaRealYDescubrimientoUsanLaReferenciaCifradaSinLeerFilasEmpresariales.

## Q2-04 Catálogo y versión CSV

Carga por proyecto, descubrimiento y diccionario sin filas; repetir conserva identificadores y versión.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

- Evidencia local previa: [CsvHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/Catalogo/CsvHttpPostgresTests.java) → cargaDescubreYRepiteConIdsEstablesSinFilasEnCatalogo.

## Q2-05 Autorización explícita de contenido

Administrar o leer metadatos no concede contenido. Crear lectura, recibir contenido y consultar recibo son capacidades independientes.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → noHayConcesionesAutomaticasNiAccesoDeAdministrador.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → crearLeerContenidoYConsultarReciboSonPermisosIndependientes.

## Q2-06 Proyecto empresa y alcance

Una concesión no cruza empresa/proyecto ni amplía ASSET a SOURCE. Reemplazar el rol no restaura concesiones antiguas.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → grantNoPuedeSubirDeActivoAFuenteNiCruzarEmpresa.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → concederNoAmpliaAlcanceFuncionalNiSeReasignaSoloTrasCambioDeRol.

## Q2-07 Representación de valores CSV

Preservar duplicados, ceros iniciales, Unicode, vacíos y anomalías. CSV vacío y literal null son VALUE; fila corta produce MISSING.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

CSV no define NULL SQL. PARSE_ERROR no se inventa si el parser no puede recuperar una celda.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → lecturaRealConservaAnomaliasOrdenUnicodeYReciboNuncaGuardaFilas.

- Evidencia local previa: [LectorCsvTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LectorCsvTests.java) → conservaOrdenProyectadoDuplicadosVaciosLiteralNullYMultilinea.

- Evidencia local previa: [LectorCsvTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LectorCsvTests.java) → ausenciasNoSeConviertenEnVaciosNiTiposInvalidosSeLimpian.

## Q2-08 Completo parcial y HTTP 201

HTTP 201 acredita recibo creado. COMPLETED/FAILED y scope.complete expresan el alcance; los límites producen un parcial explícito.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

La política de uso analítico de parciales de M4 sigue por responder; no se le impone la propuesta de M2.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → limitesFilasBytesYVacioSonEstadosExplicitos.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → ioNoMantieneTransaccionYTimeoutEntregaEstadoFallido.

## Q2-09 Vacío y cobertura desconocida

Archivo solo con cabecera puede completar con cero filas. No dividir por cero ni inventar cobertura poblacional cuando no hay total fiable.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → limitesFilasBytesYVacioSonEstadosExplicitos.

- Evidencia local previa: [LectorCsvTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LectorCsvTests.java) → vacioConCabeceraCompletaPeroMalaCabeceraNo.

## Q2-10 Proyección y referencias de versión

Validar campos contra la versión vigente y conservar su orden. metadata_version_id identifica estructura; row_number solo tiene sentido dentro de la lectura.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

row_number no es una clave global ni garantiza identidad entre lecturas o entre clientes y pedidos.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → proyeccionSeValidaContraVersionSinExigirPermisoDeDiccionario.

## Q2-11 Recibo sin filas y auditoría atómica

Consultar un recibo no entrega contenido. Historial inmutable y rollback ante fallo de auditoría.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → concesionesDuplicadasNoDejanOtorgamientoParcialYRecibosSonInmutables.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → auditoriaFallidaRevierteReciboYNoEntregaFilas.

## Q2-12 Revocación y cambio durante la lectura

Reautorizar antes de publicar/entregar. Revocar permisos o cambiar la fuente durante I/O impide entregar el resultado anterior.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → revocacionDuranteIoDescartaContenidoYNoPublicaRecibo.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → cambioDeFuenteDuranteIoDescartaContenido.

## Q2-13 Integridad y fallo de origen

No entregar celdas de un archivo alterado o no verificable; no presentar ese fallo como lectura completa o calidad aprobada.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → contenidoCorruptoFallaConReciboSinExponerValores.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → spiRechazaSnapshotDeOtroArchivoAntesDeAbrirContenido.

## Q2-14 Lectura histórica autorizada

Fuente deshabilitada/proyecto archivado impide lecturas nuevas. Recibos requieren permiso y participación vigentes; archivar no concede acceso a un usuario revocado.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → fuenteDeshabilitadaYProyectoArchivadoImpidenNuevasLecturasPeroConservanRecibos.

## Q2-15 Concurrencia y perfiles de desarrollo

Dos lecturas mantienen IDs separados; una tercera no encola. M0 aislado sin TC12 y M1 integrado con TC12 conservan sus migraciones.

Estado técnico: VERIFICADO_LOCAL. Aceptación del consumidor: PENDIENTE.

No es una prueba de carga ni un SLA. No se probó aquí el agotamiento de 1000 recibos ni una conversión de base M0 V8 a M1.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → dosLecturasConcurrentesConservanIdsDistintosSinCompartirContenido.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → terceraLecturaNoEncolaMientrasDosEstanEnIo.

- Evidencia local previa: [LecturasOpcionalesPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasOpcionalesPostgresTests.java) → componenteYEndpointsCoincidenConElPerfilSinConsultarTablasAusentes.

- Evidencia local previa: [ReubicacionV10PostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/migraciones/ReubicacionV10PostgresTests.java) → validaV10YaAplicadaDesdeLaUbicacionAnteriorSinRepararNiMigrar.

## Q2-16 Consumo y piloto real de M2

Saúl confirma consumo de LecturasApi/raw_cells_v1 y el alcance aceptable con live. Debe indicar si necesita captura para repetibilidad del piloto.

Estado técnico: PENDIENTE_CONSUMIDOR. Aceptación del consumidor: PENDIENTE.

Las pruebas del proveedor no prueban el módulo M2. El piloto propuesto de 100 clientes/20 pedidos y su oráculo no se incluyen ni se consideran ejecutados.

## Q2-17 Gobierno y responsables de negocio

Claudio confirma fuente de verdad de responsable/clasificación y distingue ausencia comprobada de evidencia insuficiente en políticas.

Estado técnico: PENDIENTE_CONSUMIDOR. Aceptación del consumidor: PENDIENTE.

created_by no es propietario de negocio; tags no implementan clasificación formal. No se declara un evaluador M3 integrado.

## Q2-18 Consumo analítico de M4

Marcelo define entrada mínima, política de parciales/vacíos y si live CSV satisface un primer caso. Identificar conector/bloqueo concreto si no basta.

Estado técnico: PENDIENTE_CONSUMIDOR. Aceptación del consumidor: PENDIENTE.

Las rutas y pruebas compartidas M4 no acreditan un cálculo real de KPIs en este artefacto. No se fijan KPIs ni políticas en nombre de M4.

## Q2-19 Capturas y reproducción exacta

Acordar necesidad, cifrado, retención, vencimiento y acceso de capturas antes de implementarlas. Un recibo live no reproduce el contenido.

Estado técnico: DIFERIDO_POR_ACORDAR. Aceptación del consumidor: PENDIENTE.

Implementado: rechazo de capture con 503 antes del I/O. No implementado: conservar/recuperar capturas. Los 7 días del mock son una propuesta; si un consumidor lo exige para Q2, registrar bloqueo o negociar alcance, sin declararlo aceptado.

- Evidencia local previa: [LecturasHttpPostgresTests.java](../../DataAnaliticsEnterprise/Backend/src/test/java/org/dataanaliticsent/TroncoComun/lecturas/LecturasHttpPostgresTests.java) → sesionCsrfJsonEstrictoYCapturasAunNoDisponibles.
