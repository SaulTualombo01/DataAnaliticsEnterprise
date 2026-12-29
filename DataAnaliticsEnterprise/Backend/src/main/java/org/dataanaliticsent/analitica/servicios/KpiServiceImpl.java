package org.dataanaliticsent.analitica.servicios;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.dataanaliticsent.analitica.dto.ExecutionState;
import org.dataanaliticsent.analitica.dto.KpiCode;
import org.dataanaliticsent.analitica.dto.KpiEvaluateRequest;
import org.dataanaliticsent.analitica.dto.KpiEvaluateResponse;
import org.dataanaliticsent.analitica.dto.KpiResult;
import org.dataanaliticsent.analitica.dto.KpiStatus;
import org.dataanaliticsent.analitica.dto.NotEvaluableReason;
import org.dataanaliticsent.analitica.dto.Scope;
import org.dataanaliticsent.analitica.dto.TimeWindow;
import org.dataanaliticsent.analitica.evaluador.EvaluadorTicketPromedio;
import org.dataanaliticsent.analitica.evaluador.EvaluadorTicketPromedio.ResultadoEvaluacion;
import org.dataanaliticsent.Catalogo.CatalogoApi;
import org.dataanaliticsent.TroncoComun.autorizacion.AutorizacionApi;
import org.dataanaliticsent.TroncoComun.autorizacion.SolicitudAcceso;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/**
 * Servicio de evaluaci\u00f3n de KPIs del M\u00f3dulo 4.
 * <p>
 * Resuelve los metadatos del activo a trav\u00e9s de {@link MetadatosActivoPort} (acceso
 * servidor-servidor, s\u00f3lo metadatos t\u00e9cnicos, sin permisos M1) y exige la autorizaci\u00f3n
 * TC13 ({@code tc13.reads.create} / {@code tc13.content.read}) antes de consultar campos ni ejecutar
 * la lectura de contenido de TC13.
 */
@Service
public class KpiServiceImpl implements KpiService {

    static final String PERMISO_EVALUAR = "m4.kpis.evaluate";

    /** Topes alineados a TC13 (no son SLA declarados). */
    static final int MAX_ROWS = 10_000;
    static final int MAX_BYTES = 10_485_760;
    static final int TIMEOUT_MS = 60_000;

    private final AutorizacionApi autorizacion;
    private final IdentidadActualApi identidad;
    private final Clock reloj;
    private final ObjectProvider<CatalogoApi> catalogo;
    private final ObjectProvider<LecturasApi> lecturas;
    private final MetadatosActivoPort metadatos;

    public KpiServiceImpl(AutorizacionApi autorizacion, IdentidadActualApi identidad, Clock reloj,
            ObjectProvider<CatalogoApi> catalogo, ObjectProvider<LecturasApi> lecturas,
            MetadatosActivoPort metadatos) {
        this.autorizacion = autorizacion;
        this.identidad = identidad;
        this.reloj = reloj;
        this.catalogo = catalogo;
        this.lecturas = lecturas;
        this.metadatos = metadatos;
    }

    @Override
    public void exigirPermisoEvaluacion(UUID projectId) {
        Objects.requireNonNull(projectId);
        autorizacion.exigir(identidad.usuarioId(),
                SolicitudAcceso.proyecto(PERMISO_EVALUAR, projectId));
    }

    @Override
    public KpiEvaluateResponse evaluar(UUID projectId, KpiEvaluateRequest solicitud) {
        Objects.requireNonNull(solicitud);
        exigirPermisoEvaluacion(projectId);

        UUID assetId = solicitud.assetId();
        boolean pideTicket = solicitud.kpiCodes().contains(KpiCode.TICKET_PROMEDIO);

        // El bean de cat\u00e1logo es necesario s\u00f3lo para la comprobaci\u00f3n de existencia (no exige M1).
        CatalogoApi catalogoApi = disponibleCatalogo();

        UUID readId = null;
        UUID sourceId = null;
        UUID metadataVersionId = null;
        ExecutionState executionState = ExecutionState.EMPTY;
        Scope scope = new Scope(true, 0, null, 0, List.of(), null, null);
        List<KpiResult> resultados = new ArrayList<>();

        if (pideTicket) {
            // Comprobaci\u00f3n servidor-servidor: no exige permisos M1, no revela existencia
            // fuera del proyecto (cada consumidor aplica su propia autorizaci\u00f3n).
            if (!catalogoApi.existeActivo(projectId, assetId)) {
                throw new AssetNoEncontradoException(projectId, assetId);
            }

            // Autorizaci\u00f3n TC13 obligatoria ANTES de consultar campos ni leer contenido:
            // evita or\u00e1culo de columnas sin permiso de lectura.
            UUID actorId = identidad.usuarioId();
            autorizacion.exigir(actorId,
                    SolicitudAcceso.recurso("tc13.reads.create", projectId,
                            SolicitudAcceso.TipoRecurso.ASSET, assetId));
            autorizacion.exigir(actorId,
                    SolicitudAcceso.recurso("tc13.content.read", projectId,
                            SolicitudAcceso.TipoRecurso.ASSET, assetId));

            // El bean de lecturas s\u00f3lo se requiere cuando realmente se va a leer contenido.

            MetadatosActivoPort.MetadatosActivo meta = metadatos.obtener(projectId, assetId);
            sourceId = meta.sourceId();
            metadataVersionId = meta.metadataVersionId();

            UUID fieldOrderId = idDeCampo(meta.campos(), "order_id");
            UUID fieldOrderDate = idDeCampo(meta.campos(), "order_date");
            UUID fieldTotalAmount = idDeCampo(meta.campos(), "total_amount");

            if (fieldOrderId == null || fieldOrderDate == null || fieldTotalAmount == null) {
                // Campos requeridos faltantes: no se intenta lectura TC13 innecesaria.
                resultados.add(resultadoTicket(new ResultadoEvaluacion.CamposFaltantes(null,
                        sourceId, metadataVersionId, null, null)));
                executionState = ExecutionState.COMPLETED;
                scope = new Scope(true, 0, "Faltan campos requeridos en el activo", 0, List.of(),
                        null, null);
            } else {
                // El bean de lecturas s\u00f3lo se requiere cuando realmente se va a leer contenido.
                LecturasApi lecturasApi = disponibleLecturas();
                List<UUID> fieldIds = List.of(fieldOrderId, fieldOrderDate, fieldTotalAmount);
                TimeWindow ventana = solicitud.window();
                ResultadoEvaluacion ticket = EvaluadorTicketPromedio.evaluar(
                        leerTC13(lecturasApi, projectId, assetId, metadataVersionId, fieldIds),
                        fieldOrderId, fieldOrderDate, fieldTotalAmount,
                        ventana == null ? null : ventana.from(),
                        ventana == null ? null : ventana.to());
                readId = ticket.readId();
                executionState = estadoDe(ticket);
                scope = scopeDe(ticket);
                resultados.add(resultadoTicket(ticket));
            }
        }

        solicitud.kpiCodes().stream()
                .filter(codigo -> codigo != KpiCode.TICKET_PROMEDIO)
                .forEach(codigo -> resultados.add(KpiResult.noEvaluable(codigo,
                        NotEvaluableReason.KPI_NOT_IMPLEMENTED)));

        return new KpiEvaluateResponse(UUID.randomUUID(), readId, sourceId, metadataVersionId,
                assetId, executionState, scope, OffsetDateTime.now(reloj), resultados);
    }

    private LecturasApi.Resultado leerTC13(LecturasApi api, UUID projectId, UUID assetId,
            UUID metadataVersionId, List<UUID> fieldIds) {
        try {
            return api.leer(projectId, new LecturasApi.Solicitud(assetId, metadataVersionId, fieldIds,
                    "live", MAX_ROWS, MAX_BYTES, TIMEOUT_MS));
        } catch (LecturasException e) {
            throw e; // M4ErroresAdvice traduce a 403/404/503
        }
    }

    private static UUID idDeCampo(List<MetadatosActivoPort.CampoActivo> campos, String nombreBuscado) {
        if (campos == null) {
            return null;
        }
        for (MetadatosActivoPort.CampoActivo campo : campos) {
            if (campo.name() != null && campo.name().equalsIgnoreCase(nombreBuscado)
                    && campo.status() != null
                    && campo.status().equalsIgnoreCase("ACTIVE")) {
                return campo.id();
            }
        }
        return null;
    }

    private static ExecutionState estadoDe(ResultadoEvaluacion ticket) {
        return switch (ticket) {
            case ResultadoEvaluacion.Completada c -> ExecutionState.COMPLETED;
            case ResultadoEvaluacion.Parcial p -> ExecutionState.PARTIAL;
            case ResultadoEvaluacion.Vacia v -> ExecutionState.EMPTY;
            case ResultadoEvaluacion.CamposFaltantes c -> ExecutionState.COMPLETED;
            case ResultadoEvaluacion.ClaveDuplicada c -> ExecutionState.COMPLETED;
            case ResultadoEvaluacion.AnomaliasExcedenTolerancia a -> ExecutionState.COMPLETED;
            case ResultadoEvaluacion.SinFilasEnVentana s -> ExecutionState.COMPLETED;
        };
    }

    private static Scope scopeDe(ResultadoEvaluacion ticket) {
        return switch (ticket) {
            case ResultadoEvaluacion.Completada c ->
                    new Scope(true, c.rowsEvaluated(), null, 0, List.of(), c.expectedRows(), c.coverageRatio());
            case ResultadoEvaluacion.Parcial p ->
                    new Scope(false, 0, p.reason(), 0, List.of(), p.expectedRows(), p.coverageRatio());
            case ResultadoEvaluacion.Vacia v ->
                    new Scope(true, 0, null, 0, List.of(), v.expectedRows(), v.coverageRatio());
            case ResultadoEvaluacion.CamposFaltantes c ->
                    new Scope(true, 0, "Faltan campos requeridos en el activo", 0, List.of(),
                            c.expectedRows(), c.coverageRatio());
            case ResultadoEvaluacion.ClaveDuplicada c ->
                    new Scope(true, 0, "Clave duplicada en order_id", 0, List.of(),
                            c.expectedRows(), c.coverageRatio());
            case ResultadoEvaluacion.AnomaliasExcedenTolerancia a ->
                    new Scope(true, 0, "Filas excluidas por anomalías", a.rowsExcluded(),
                            a.exclusionReasons(), a.expectedRows(), a.coverageRatio());
            case ResultadoEvaluacion.SinFilasEnVentana s ->
                    new Scope(true, 0, "Sin filas en la ventana", 0, List.of(),
                            s.expectedRows(), s.coverageRatio());
        };
    }

    private static KpiResult resultadoTicket(ResultadoEvaluacion ticket) {
        return switch (ticket) {
            case ResultadoEvaluacion.Completada c ->
                    KpiResult.sinUmbrales(KpiCode.TICKET_PROMEDIO, c.ticketPromedio(), KpiStatus.OK);
            default -> KpiResult.noEvaluable(KpiCode.TICKET_PROMEDIO, motivoDe(ticket));
        };
    }

    private static NotEvaluableReason motivoDe(ResultadoEvaluacion ticket) {
        return switch (ticket) {
            case ResultadoEvaluacion.Parcial p -> NotEvaluableReason.PARTIAL_INPUT;
            case ResultadoEvaluacion.Vacia v -> NotEvaluableReason.EMPTY_INPUT;
            case ResultadoEvaluacion.CamposFaltantes c -> NotEvaluableReason.MISSING_REQUIRED_FIELDS;
            case ResultadoEvaluacion.ClaveDuplicada c -> NotEvaluableReason.DUPLICATE_KEY;
            case ResultadoEvaluacion.AnomaliasExcedenTolerancia a ->
                    NotEvaluableReason.ANOMALOUS_ROWS_EXCEED_TOLERANCE;
            case ResultadoEvaluacion.SinFilasEnVentana s -> NotEvaluableReason.NO_ROWS_IN_WINDOW;
            default -> NotEvaluableReason.KPI_NOT_IMPLEMENTED;
        };
    }

    private CatalogoApi disponibleCatalogo() {
        CatalogoApi api = catalogo.getIfAvailable();
        if (api == null) {
            throw new LecturasApiNoDisponibleException();
        }
        return api;
    }

    private LecturasApi disponibleLecturas() {
        LecturasApi api = lecturas.getIfAvailable();
        if (api == null) {
            throw new LecturasApiNoDisponibleException();
        }
        return api;
    }
}
