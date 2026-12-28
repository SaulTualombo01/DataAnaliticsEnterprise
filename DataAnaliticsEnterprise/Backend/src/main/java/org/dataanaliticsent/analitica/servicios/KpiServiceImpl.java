package org.dataanaliticsent.analitica.servicios;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.dataanaliticsent.analitica.dto.ExecutionState;
import org.dataanaliticsent.analitica.dto.KpiCode;
import org.dataanaliticsent.analitica.dto.KpiEvaluateRequest;
import org.dataanaliticsent.analitica.dto.KpiEvaluateResponse;
import org.dataanaliticsent.analitica.dto.KpiResult;
import org.dataanaliticsent.analitica.dto.KpiStatus;
import org.dataanaliticsent.analitica.dto.Scope;
import org.dataanaliticsent.analitica.dto.TimeWindow;
import org.dataanaliticsent.analitica.evaluador.EvaluadorTicketPromedio;
import org.dataanaliticsent.analitica.evaluador.EvaluadorTicketPromedio.ResultadoEvaluacion;
import org.dataanaliticsent.Catalogo.CatalogoApi.CampoCatalogo;
import org.dataanaliticsent.Catalogo.CatalogoApi.DetalleActivo;
import org.dataanaliticsent.Catalogo.CatalogoApi;
import org.dataanaliticsent.TroncoComun.autorizacion.AutorizacionApi;
import org.dataanaliticsent.TroncoComun.autorizacion.SolicitudAcceso;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.dataanaliticsent.analitica.dto.NotEvaluableReason;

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

    public KpiServiceImpl(AutorizacionApi autorizacion, IdentidadActualApi identidad, Clock reloj,
            ObjectProvider<CatalogoApi> catalogo, ObjectProvider<LecturasApi> lecturas) {
        this.autorizacion = autorizacion;
        this.identidad = identidad;
        this.reloj = reloj;
        this.catalogo = catalogo;
        this.lecturas = lecturas;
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
        DetalleActivo activo = activoDelProyecto(projectId, assetId);

        List<KpiResult> resultados = new ArrayList<>();
        UUID readId = null;
        ExecutionState executionState = ExecutionState.EMPTY;
        Scope scope = new Scope(true, 0, null, 0, List.of(), null, null);

        boolean pideTicket = solicitud.kpiCodes().contains(KpiCode.TICKET_PROMEDIO);

        if (pideTicket) {
            ResultadoEvaluacion ticket = evaluarTicketPromedio(projectId, activo, solicitud.window());
            readId = ticket.readId();
            executionState = estadoDe(ticket);
            scope = scopeDe(ticket);
            resultados.add(resultadoTicket(ticket));
        }

        solicitud.kpiCodes().stream()
                .filter(codigo -> codigo != KpiCode.TICKET_PROMEDIO)
                .forEach(codigo -> resultados.add(KpiResult.noEvaluable(codigo,
                        NotEvaluableReason.KPI_NOT_IMPLEMENTED)));

        return new KpiEvaluateResponse(
                UUID.randomUUID(), readId, activo.sourceId(), activo.metadataVersionId(), assetId,
                executionState, scope, OffsetDateTime.now(reloj), resultados);
    }

    /** Resuelve el activo del proyecto; lanza {@code AssetNoEncontradoException} si no pertenece al proyecto. */
    private DetalleActivo activoDelProyecto(UUID projectId, UUID assetId) {
        CatalogoApi api = disponibleCatalogo();
        if (api == null) {
            throw new LecturasApiNoDisponibleException();
        }
        Optional<DetalleActivo> activo = api.consultarActivo(projectId, assetId);
        if (activo == null || activo.isEmpty()) {
            throw new AssetNoEncontradoException(projectId, assetId);
        }
        return activo.get();
    }

    /** Evalúa TICKET_PROMEDIO consultando catálogo y lectura real de TC13. */
    private ResultadoEvaluacion evaluarTicketPromedio(UUID projectId, DetalleActivo activo,
            TimeWindow ventana) {
        CatalogoApi api = disponibleCatalogo();
        if (api == null) {
            throw new LecturasApiNoDisponibleException();
        }
        List<CampoCatalogo> campos = api.listarCampos(projectId, activo.id());

        UUID fieldOrderId = idDeCampo(campos, "order_id");
        UUID fieldOrderDate = idDeCampo(campos, "order_date");
        UUID fieldTotalAmount = idDeCampo(campos, "total_amount");

        // Faltan campos requeridos: no se intenta lectura TC13 innecesaria.
        if (fieldOrderId == null || fieldOrderDate == null || fieldTotalAmount == null) {
            return new ResultadoEvaluacion.CamposFaltantes(
                    (UUID) null, activo.sourceId(), activo.metadataVersionId(), null, null);
        }

        List<UUID> fieldIds = List.of(fieldOrderId, fieldOrderDate, fieldTotalAmount);

        LecturasApi.Resultado resultado;
        try {
            resultado = disponibleLecturas().leer(projectId,
                    new LecturasApi.Solicitud(activo.id(), activo.metadataVersionId(), fieldIds,
                            "live", MAX_ROWS, MAX_BYTES, TIMEOUT_MS));
        } catch (LecturasException e) {
            throw e; // M4ErroresAdvice traduce a 403/404/503
        }

        return EvaluadorTicketPromedio.evaluar(resultado, fieldOrderId, fieldOrderDate,
                fieldTotalAmount,
                ventana == null ? null : ventana.from(),
                ventana == null ? null : ventana.to());
    }

    private static UUID idDeCampo(List<CampoCatalogo> campos, String nombreBuscado) {
        if (campos == null) {
            return null;
        }
        for (CampoCatalogo campo : campos) {
            if (campo.name() != null && campo.name().equalsIgnoreCase(nombreBuscado)
                    && campo.status() != null
                    && campo.status().name().equalsIgnoreCase("ACTIVE")) {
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
        return catalogo.getIfAvailable();
    }

    private LecturasApi disponibleLecturas() {
        LecturasApi api = lecturas.getIfAvailable();
        if (api == null) {
            throw new LecturasApiNoDisponibleException();
        }
        return api;
    }
}
