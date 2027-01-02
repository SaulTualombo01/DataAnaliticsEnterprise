package org.dataanaliticsent.analitica.servicios;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.dataanaliticsent.analitica.dto.ExecutionState;
import org.dataanaliticsent.analitica.dto.KpiCode;
import org.dataanaliticsent.analitica.dto.KpiEvaluateRequest;
import org.dataanaliticsent.analitica.dto.KpiEvaluateResponse;
import org.dataanaliticsent.analitica.dto.KpiResult;
import org.dataanaliticsent.analitica.dto.KpiStatus;
import org.dataanaliticsent.analitica.dto.NotEvaluableReason;
import org.dataanaliticsent.Catalogo.CatalogoApi;
import org.dataanaliticsent.analitica.servicios.MetadatosActivoPort.CampoActivo;
import org.dataanaliticsent.analitica.servicios.MetadatosActivoPort.MetadatosActivo;
import org.dataanaliticsent.TroncoComun.autorizacion.AccesoDenegadoException;
import org.dataanaliticsent.TroncoComun.autorizacion.AutorizacionApi;
import org.dataanaliticsent.TroncoComun.autorizacion.DecisionAcceso.Motivo;
import org.dataanaliticsent.TroncoComun.autorizacion.SolicitudAcceso;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class KpiServiceImplTests {

    private static final Instant AHORA = Instant.parse("2026-11-16T12:00:00Z");

    private static final UUID actorId = UUID.randomUUID();
    private static final UUID projectId = UUID.randomUUID();
    private static final UUID assetId = UUID.randomUUID();
    private static final UUID sourceId = UUID.randomUUID();
    private static final UUID metadataVersionId = UUID.randomUUID();
    private static final UUID fieldOrderId = UUID.randomUUID();
    private static final UUID fieldFecha = UUID.randomUUID();
    private static final UUID fieldMonto = UUID.randomUUID();

    private AutorizacionApi autorizacion;
    private IdentidadActualApi identidad;
    private ObjectProvider<CatalogoApi> catalogo;
    private ObjectProvider<LecturasApi> lecturas;
    private MetadatosActivoPort metadatos;
    private KpiServiceImpl servicio;

    @BeforeEach
    void preparar() {
        autorizacion = mock(AutorizacionApi.class);
        identidad = mock(IdentidadActualApi.class);
        when(identidad.usuarioId()).thenReturn(actorId);
        catalogo = mock(ObjectProvider.class);
        lecturas = mock(ObjectProvider.class);
        metadatos = mock(MetadatosActivoPort.class);
        servicio = new KpiServiceImpl(autorizacion, identidad,
                Clock.fixed(AHORA, ZoneOffset.UTC), catalogo, lecturas, metadatos);
    }

    @Test
    void exigePermisoDelProyectoAntesDeCualquierConsulta() {
        doThrow(new AccesoDenegadoException(Motivo.PERMISO_NO_CONCEDIDO))
                .when(autorizacion).exigir(actorId, SolicitudAcceso.proyecto(KpiServiceImpl.PERMISO_EVALUAR, projectId));

        assertThrows(AccesoDenegadoException.class,
                () -> servicio.evaluar(projectId, solicitud(KpiCode.TICKET_PROMEDIO)));

        verifyNoInteractions(catalogo);
        verifyNoInteractions(lecturas);
        verifyNoInteractions(metadatos);
    }

    @Test
    void activoNoEncontradoLanzaExcepcionSinConsultarMetadatosNiLectura() {
        CatalogoApi api = mock(CatalogoApi.class);
        when(api.existeActivo(projectId, assetId)).thenReturn(false);
        when(catalogo.getIfAvailable()).thenReturn(api);

        assertThrows(AssetNoEncontradoException.class,
                () -> servicio.evaluar(projectId, solicitud(KpiCode.TICKET_PROMEDIO)));

        verifyNoInteractions(lecturas);
        verifyNoInteractions(metadatos);
    }

    @Test
    void camposFaltantesDevuelveTicketNoEvaluableSinLecturaTC13() {
        CatalogoApi api = mock(CatalogoApi.class);
        when(api.existeActivo(projectId, assetId)).thenReturn(true);
        when(catalogo.getIfAvailable()).thenReturn(api);
        when(metadatos.obtener(projectId, assetId)).thenReturn(new MetadatosActivo(sourceId, metadataVersionId,
                List.of(new CampoActivo(fieldOrderId, "order_id", "ACTIVE"))));

        KpiEvaluateResponse respuesta = servicio.evaluar(projectId, solicitud(KpiCode.TICKET_PROMEDIO));

        assertEquals(ExecutionState.COMPLETED, respuesta.executionState());
        assertEquals(0, respuesta.scope().rowsEvaluated());
        assertNull(respuesta.readId());
        assertEquals(sourceId, respuesta.sourceId());
        assertEquals(metadataVersionId, respuesta.metadataVersionId());
        KpiResult ticket = respuesta.results().getFirst();
        assertNull(ticket.value());
        assertEquals(KpiStatus.NOT_EVALUABLE, ticket.status());
        assertEquals(NotEvaluableReason.MISSING_REQUIRED_FIELDS, ticket.notEvaluableReason());
        verifyNoInteractions(lecturas);
    }

    @Test
    void lecturaRealTC13CalculaTicketPromedioConConcesionesTc13() {
        CatalogoApi api = mock(CatalogoApi.class);
        when(api.existeActivo(projectId, assetId)).thenReturn(true);
        when(catalogo.getIfAvailable()).thenReturn(api);
        when(metadatos.obtener(projectId, assetId)).thenReturn(new MetadatosActivo(sourceId, metadataVersionId,
                List.of(
                        new CampoActivo(fieldOrderId, "order_id", "ACTIVE"),
                        new CampoActivo(fieldFecha, "order_date", "ACTIVE"),
                        new CampoActivo(fieldMonto, "total_amount", "ACTIVE"))));

        LecturasApi apiLecturas = mock(LecturasApi.class);
        when(apiLecturas.leer(eq(projectId), any())).thenReturn(resultadoCompleto());
        when(lecturas.getIfAvailable()).thenReturn(apiLecturas);

        KpiEvaluateResponse respuesta = servicio.evaluar(projectId, solicitud(KpiCode.TICKET_PROMEDIO));

        assertEquals(ExecutionState.COMPLETED, respuesta.executionState());
        assertEquals(3, respuesta.scope().rowsEvaluated());
        assertNotNull(respuesta.readId());
        assertEquals(sourceId, respuesta.sourceId());
        assertEquals(metadataVersionId, respuesta.metadataVersionId());
        KpiResult ticket = respuesta.results().getFirst();
        assertEquals(new BigDecimal("42.13"), ticket.value());
        assertEquals(KpiStatus.OK, ticket.status());

        verify(autorizacion).exigir(actorId,
                SolicitudAcceso.recurso("tc13.reads.create", projectId, SolicitudAcceso.TipoRecurso.ASSET, assetId));
        verify(autorizacion).exigir(actorId,
                SolicitudAcceso.recurso("tc13.content.read", projectId, SolicitudAcceso.TipoRecurso.ASSET, assetId));
        verify(apiLecturas).leer(eq(projectId), any());
    }

    @Test
    void lecturaFallbackDevuelvePartialSinValor() {
        CatalogoApi api = mock(CatalogoApi.class);
        when(api.existeActivo(projectId, assetId)).thenReturn(true);
        when(catalogo.getIfAvailable()).thenReturn(api);
        when(metadatos.obtener(projectId, assetId)).thenReturn(new MetadatosActivo(sourceId, metadataVersionId,
                List.of(
                        new CampoActivo(fieldOrderId, "order_id", "ACTIVE"),
                        new CampoActivo(fieldFecha, "order_date", "ACTIVE"),
                        new CampoActivo(fieldMonto, "total_amount", "ACTIVE"))));

        LecturasApi apiLecturas = mock(LecturasApi.class);
        when(apiLecturas.leer(eq(projectId), any())).thenReturn(resultadoFallido());
        when(lecturas.getIfAvailable()).thenReturn(apiLecturas);

        KpiEvaluateResponse respuesta = servicio.evaluar(projectId, solicitud(KpiCode.TICKET_PROMEDIO));

        assertEquals(ExecutionState.PARTIAL, respuesta.executionState());
        assertFalse(respuesta.scope().complete());
        KpiResult ticket = respuesta.results().getFirst();
        assertNull(ticket.value());
        assertEquals(KpiStatus.NOT_EVALUABLE, ticket.status());
        assertEquals(NotEvaluableReason.PARTIAL_INPUT, ticket.notEvaluableReason());
    }

    @Test
    void sinConcesionTc13NoConsultaCamposNiLectura() {
        CatalogoApi api = mock(CatalogoApi.class);
        when(api.existeActivo(projectId, assetId)).thenReturn(true);
        when(catalogo.getIfAvailable()).thenReturn(api);

        doThrow(new AccesoDenegadoException(Motivo.PERMISO_NO_CONCEDIDO))
                .when(autorizacion).exigir(actorId,
                        SolicitudAcceso.recurso("tc13.reads.create", projectId,
                                SolicitudAcceso.TipoRecurso.ASSET, assetId));

        assertThrows(AccesoDenegadoException.class,
                () -> servicio.evaluar(projectId, solicitud(KpiCode.TICKET_PROMEDIO)));

        verifyNoInteractions(metadatos);
        verifyNoInteractions(lecturas);
    }

    @Test
    void sinContrasennaContenidoNoLeeCamposNiLectura() {
        CatalogoApi api = mock(CatalogoApi.class);
        when(api.existeActivo(projectId, assetId)).thenReturn(true);
        when(catalogo.getIfAvailable()).thenReturn(api);
        when(metadatos.obtener(projectId, assetId)).thenReturn(new MetadatosActivo(sourceId, metadataVersionId,
                List.of(
                        new CampoActivo(fieldOrderId, "order_id", "ACTIVE"),
                        new CampoActivo(fieldFecha, "order_date", "ACTIVE"),
                        new CampoActivo(fieldMonto, "total_amount", "ACTIVE"))));

        doThrow(new AccesoDenegadoException(Motivo.PERMISO_NO_CONCEDIDO))
                .when(autorizacion).exigir(actorId,
                        SolicitudAcceso.recurso("tc13.content.read", projectId,
                                SolicitudAcceso.TipoRecurso.ASSET, assetId));

        assertThrows(AccesoDenegadoException.class,
                () -> servicio.evaluar(projectId, solicitud(KpiCode.TICKET_PROMEDIO)));

        verifyNoInteractions(metadatos);
        verifyNoInteractions(lecturas);
    }

    @Test
    void lecturasApiNoDisponibleEnPerfilM0LanzaExcepcion() {
        CatalogoApi api = mock(CatalogoApi.class);
        when(api.existeActivo(projectId, assetId)).thenReturn(true);
        when(catalogo.getIfAvailable()).thenReturn(api);
        when(metadatos.obtener(projectId, assetId)).thenReturn(new MetadatosActivo(sourceId, metadataVersionId,
                List.of(
                        new CampoActivo(fieldOrderId, "order_id", "ACTIVE"),
                        new CampoActivo(fieldFecha, "order_date", "ACTIVE"),
                        new CampoActivo(fieldMonto, "total_amount", "ACTIVE"))));
        when(lecturas.getIfAvailable()).thenReturn(null);

        assertThrows(LecturasApiNoDisponibleException.class,
                () -> servicio.evaluar(projectId, solicitud(KpiCode.TICKET_PROMEDIO)));
    }

    @Test
    void lecturasExceptionBusySePropaga() {
        CatalogoApi api = mock(CatalogoApi.class);
        when(api.existeActivo(projectId, assetId)).thenReturn(true);
        when(catalogo.getIfAvailable()).thenReturn(api);
        when(metadatos.obtener(projectId, assetId)).thenReturn(new MetadatosActivo(sourceId, metadataVersionId,
                List.of(
                        new CampoActivo(fieldOrderId, "order_id", "ACTIVE"),
                        new CampoActivo(fieldFecha, "order_date", "ACTIVE"),
                        new CampoActivo(fieldMonto, "total_amount", "ACTIVE"))));

        LecturasApi apiLecturas = mock(LecturasApi.class);
        when(apiLecturas.leer(eq(projectId), any()))
                .thenThrow(new LecturasException(LecturasException.Codigo.BUSY));
        when(lecturas.getIfAvailable()).thenReturn(apiLecturas);

        assertThrows(LecturasException.class,
                () -> servicio.evaluar(projectId, solicitud(KpiCode.TICKET_PROMEDIO)));
    }

    @Test
    void codigosNoImplementadosNoSonEvaluables() {
        CatalogoApi api = mock(CatalogoApi.class);
        when(api.existeActivo(projectId, assetId)).thenReturn(true);
        when(catalogo.getIfAvailable()).thenReturn(api);
        when(metadatos.obtener(projectId, assetId)).thenReturn(new MetadatosActivo(sourceId, metadataVersionId,
                List.of(
                        new CampoActivo(fieldOrderId, "order_id", "ACTIVE"),
                        new CampoActivo(fieldFecha, "order_date", "ACTIVE"),
                        new CampoActivo(fieldMonto, "total_amount", "ACTIVE"))));

        LecturasApi apiLecturas = mock(LecturasApi.class);
        when(apiLecturas.leer(eq(projectId), any())).thenReturn(resultadoCompleto());
        when(lecturas.getIfAvailable()).thenReturn(apiLecturas);

        KpiEvaluateResponse respuesta = servicio.evaluar(projectId,
                solicitud(KpiCode.DQ_VALIDEZ, KpiCode.TICKET_PROMEDIO));

        KpiResult ticket = respuesta.results().stream()
                .filter(r -> r.kpiCode() == KpiCode.TICKET_PROMEDIO).findFirst().orElseThrow();
        KpiResult dq = respuesta.results().stream()
                .filter(r -> r.kpiCode() == KpiCode.DQ_VALIDEZ).findFirst().orElseThrow();
        assertEquals(KpiStatus.NOT_EVALUABLE, dq.status());
        assertEquals(NotEvaluableReason.KPI_NOT_IMPLEMENTED, dq.notEvaluableReason());
        assertEquals(new BigDecimal("42.13"), ticket.value());
    }

    // ---------- helpers ----------

    private static MetadatosActivo metadatosActivo() {
        return new MetadatosActivo(sourceId, metadataVersionId, List.of(
                new CampoActivo(fieldOrderId, "order_id", "ACTIVE"),
                new CampoActivo(fieldFecha, "order_date", "ACTIVE"),
                new CampoActivo(fieldMonto, "total_amount", "ACTIVE")));
    }

    private static KpiEvaluateRequest solicitud(KpiCode... codigos) {
        return new KpiEvaluateRequest(assetId, List.of(codigos), null);
    }

    private static LecturasApi.Resultado resultadoCompleto() {
        LecturasApi.Recibo recibo = new LecturasApi.Recibo(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), projectId,
                UUID.randomUUID(), assetId, UUID.randomUUID(),
                List.of(fieldOrderId, fieldFecha, fieldMonto),
                AHORA, "live", "COMPLETED",
                new LecturasApi.Alcance("asset", true, null),
                new LecturasApi.Conteos(3, 3L, 200L, 1.0), null, "raw_cells_v1");
        return new LecturasApi.Resultado(recibo, filasValidas());
    }

    private static LecturasApi.Resultado resultadoFallido() {
        LecturasApi.Recibo recibo = new LecturasApi.Recibo(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), projectId,
                UUID.randomUUID(), assetId, UUID.randomUUID(),
                List.of(fieldOrderId, fieldFecha, fieldMonto),
                AHORA, "live", "FAILED",
                new LecturasApi.Alcance("asset", false, "ROW_LIMIT"),
                new LecturasApi.Conteos(2, 5L, 100L, 0.4), null, "raw_cells_v1");
        return new LecturasApi.Resultado(recibo, filasParciales());
    }

    private static List<LecturasApi.Fila> filasValidas() {
        LecturasApi.Celda c1 = new LecturasApi.Celda(fieldOrderId, LecturasApi.EstadoCelda.VALUE, "P-001");
        LecturasApi.Celda c2 = new LecturasApi.Celda(fieldFecha, LecturasApi.EstadoCelda.VALUE, "2026-11-10T10:00:00Z");
        LecturasApi.Celda c3 = new LecturasApi.Celda(fieldMonto, LecturasApi.EstadoCelda.VALUE, "42.50");
        LecturasApi.Celda c4 = new LecturasApi.Celda(fieldOrderId, LecturasApi.EstadoCelda.VALUE, "P-002");
        LecturasApi.Celda c5 = new LecturasApi.Celda(fieldFecha, LecturasApi.EstadoCelda.VALUE, "2026-11-11T10:00:00Z");
        LecturasApi.Celda c6 = new LecturasApi.Celda(fieldMonto, LecturasApi.EstadoCelda.VALUE, "44.10");
        LecturasApi.Celda c7 = new LecturasApi.Celda(fieldOrderId, LecturasApi.EstadoCelda.VALUE, "P-003");
        LecturasApi.Celda c8 = new LecturasApi.Celda(fieldFecha, LecturasApi.EstadoCelda.VALUE, "2026-11-12T10:00:00Z");
        LecturasApi.Celda c9 = new LecturasApi.Celda(fieldMonto, LecturasApi.EstadoCelda.VALUE, "39.80");
        return List.of(
                new LecturasApi.Fila(1, List.of(c1, c2, c3)),
                new LecturasApi.Fila(2, List.of(c4, c5, c6)),
                new LecturasApi.Fila(3, List.of(c7, c8, c9)));
    }

    private static List<LecturasApi.Fila> filasParciales() {
        LecturasApi.Celda c1 = new LecturasApi.Celda(fieldOrderId, LecturasApi.EstadoCelda.VALUE, "P-001");
        LecturasApi.Celda c2 = new LecturasApi.Celda(fieldFecha, LecturasApi.EstadoCelda.VALUE, "2026-11-10T10:00:00Z");
        LecturasApi.Celda c3 = new LecturasApi.Celda(fieldMonto, LecturasApi.EstadoCelda.VALUE, "42.50");
        return List.of(new LecturasApi.Fila(1, List.of(c1, c2, c3)));
    }
}
