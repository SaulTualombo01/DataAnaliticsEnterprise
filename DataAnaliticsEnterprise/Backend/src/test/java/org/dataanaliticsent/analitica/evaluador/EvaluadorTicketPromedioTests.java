package org.dataanaliticsent.analitica.evaluador;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;

/** Pruebas del motor puro de TICKET_PROMEDIO (Q07/Q08), sin Spring ni JDBC. */
class EvaluadorTicketPromedioTests {

    private static final UUID READ_ID = UUID.randomUUID();
    private static final UUID SOURCE_ID = UUID.randomUUID();
    private static final UUID METADATA_VERSION_ID = UUID.randomUUID();
    private static final UUID F_ORDER = UUID.randomUUID();
    private static final UUID F_FECHA = UUID.randomUUID();
    private static final UUID F_MONTO = UUID.randomUUID();

    private static LecturasApi.Recibo recibo(String executionState, boolean complete,
            String partialReason, int returned, Long expected, Double coverage) {
        return new LecturasApi.Recibo(
                READ_ID, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                SOURCE_ID, UUID.randomUUID(), METADATA_VERSION_ID,
                List.of(F_ORDER, F_FECHA, F_MONTO),
                Instant.parse("2026-11-16T12:00:00Z"), "live", executionState,
                new LecturasApi.Alcance("asset", complete, partialReason),
                new LecturasApi.Conteos(returned, expected, 100L, coverage),
                null, "raw_cells_v1");
    }

    private static LecturasApi.Fila fila(long numero, String order, String fecha, String monto) {
        return new LecturasApi.Fila(numero, List.of(
                new LecturasApi.Celda(F_ORDER, LecturasApi.EstadoCelda.VALUE, order),
                new LecturasApi.Celda(F_FECHA, LecturasApi.EstadoCelda.VALUE, fecha),
                new LecturasApi.Celda(F_MONTO, LecturasApi.EstadoCelda.VALUE, monto)));
    }

    private static LecturasApi.Resultado resultado(LecturasApi.Recibo recibo,
            LecturasApi.Fila... filas) {
        return new LecturasApi.Resultado(recibo, List.of(filas));
    }

    // ---------- Cálculo feliz ----------

    @Test
    void calculaPromedioConRedondeoHalfUp() {
        var res = resultado(recibo("COMPLETED", true, null, 3, 3L, 1.0),
                fila(1, "P-001", "2026-11-10T10:00:00Z", "42.50"),
                fila(2, "P-002", "2026-11-11T10:00:00Z", "44.10"),
                fila(3, "P-003", "2026-11-12T10:00:00Z", "39.80"));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.Completada.class);
        var c = (EvaluadorTicketPromedio.ResultadoEvaluacion.Completada) ev;
        assertEquals(new BigDecimal("42.13"), c.ticketPromedio()); // (42.50+44.10+39.80)/3 = 42.1333 -> 42.13
        assertEquals(3, c.rowsEvaluated());
        assertEquals(READ_ID, c.readId());
        assertEquals(SOURCE_ID, c.sourceId());
        assertEquals(METADATA_VERSION_ID, c.metadataVersionId());
    }

    @Test
    void respetaCerosInicialesOrderIdNoDeduplica() {
        var res = resultado(recibo("COMPLETED", true, null, 2, 2L, 1.0),
                fila(1, "001", "2026-11-10T10:00:00Z", "10.00"),
                fila(2, "1", "2026-11-11T10:00:00Z", "20.00"));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.Completada.class);
        var c = (EvaluadorTicketPromedio.ResultadoEvaluacion.Completada) ev;
        assertEquals(new BigDecimal("15.00"), c.ticketPromedio());
    }

    @Test
    void celdasEnOrdenInvertidoCalculanCorrectamentePorFieldId() {
        // Las celdas llegan en orden total_amount, order_id, order_date (invertido vs fieldIds).
        LecturasApi.Celda cMonto1 = new LecturasApi.Celda(F_MONTO, LecturasApi.EstadoCelda.VALUE, "42.50");
        LecturasApi.Celda cOrder1 = new LecturasApi.Celda(F_ORDER, LecturasApi.EstadoCelda.VALUE, "P-001");
        LecturasApi.Celda cFecha1 = new LecturasApi.Celda(F_FECHA, LecturasApi.EstadoCelda.VALUE, "2026-11-10T10:00:00Z");
        LecturasApi.Celda cMonto2 = new LecturasApi.Celda(F_MONTO, LecturasApi.EstadoCelda.VALUE, "44.10");
        LecturasApi.Celda cOrder2 = new LecturasApi.Celda(F_ORDER, LecturasApi.EstadoCelda.VALUE, "P-002");
        LecturasApi.Celda cFecha2 = new LecturasApi.Celda(F_FECHA, LecturasApi.EstadoCelda.VALUE, "2026-11-11T10:00:00Z");
        LecturasApi.Celda cMonto3 = new LecturasApi.Celda(F_MONTO, LecturasApi.EstadoCelda.VALUE, "39.80");
        LecturasApi.Celda cOrder3 = new LecturasApi.Celda(F_ORDER, LecturasApi.EstadoCelda.VALUE, "P-003");
        LecturasApi.Celda cFecha3 = new LecturasApi.Celda(F_FECHA, LecturasApi.EstadoCelda.VALUE, "2026-11-12T10:00:00Z");
        var res = resultado(recibo("COMPLETED", true, null, 3, 3L, 1.0),
                new LecturasApi.Fila(1, List.of(cMonto1, cOrder1, cFecha1)),
                new LecturasApi.Fila(2, List.of(cMonto2, cOrder2, cFecha2)),
                new LecturasApi.Fila(3, List.of(cMonto3, cOrder3, cFecha3)));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.Completada.class);
        var c = (EvaluadorTicketPromedio.ResultadoEvaluacion.Completada) ev;
        assertEquals(new BigDecimal("42.13"), c.ticketPromedio());
        assertEquals(3, c.rowsEvaluated());
    }

    // ---------- partial ----------

    @Test
    void lecturaFailedDevuelvePartialSinValor() {
        var res = resultado(recibo("FAILED", false, "ROW_LIMIT", 2, 5L, 0.4),
                fila(1, "P-001", "2026-11-10T10:00:00Z", "42.50"));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.Parcial.class);
        var p = (EvaluadorTicketPromedio.ResultadoEvaluacion.Parcial) ev;
        assertEquals("ROW_LIMIT", p.reason());
        assertEquals(READ_ID, p.readId());
        assertEquals(5L, p.expectedRows());
        assertEquals(0.4, p.coverageRatio());
    }

    @Test
    void scopeIncompletoDevuelvePartialAunqueExecutionStateCompleted() {
        var res = resultado(recibo("COMPLETED", false, "BYTE_LIMIT", 1, 10L, 0.1),
                fila(1, "P-001", "2026-11-10T10:00:00Z", "42.50"));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.Parcial.class);
    }

    // ---------- empty ----------

    @Test
    void sinFilasDevuelveEmptySinValor() {
        var res = resultado(recibo("COMPLETED", true, null, 0, 0L, null));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.Vacia.class);
        var v = (EvaluadorTicketPromedio.ResultadoEvaluacion.Vacia) ev;
        assertEquals(0L, v.expectedRows());
        assertNull(v.coverageRatio());
    }

    // ---------- campos faltantes ----------

    @Test
    void campoNoEncontradoEnCeldasExcluyeFilaConMissingValue() {
        // fieldOrderId no coincide con ninguna celda de la fila -> celda ausente -> MISSING_VALUE.
        var res = resultado(recibo("COMPLETED", true, null, 1, 2L, 1.0),
                fila(1, "P-001", "2026-11-10T10:00:00Z", "42.50"));
        var ev = EvaluadorTicketPromedio.evaluar(res, UUID.randomUUID(), F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.AnomaliasExcedenTolerancia.class);
        var a = (EvaluadorTicketPromedio.ResultadoEvaluacion.AnomaliasExcedenTolerancia) ev;
        assertEquals(1, a.rowsExcluded());
        assertEquals(List.of("MISSING_VALUE"), a.exclusionReasons());
    }

    // ---------- duplicate key ----------

    @Test
    void orderIdDuplicadoInvalidaTodaEvaluacion() {
        var res = resultado(recibo("COMPLETED", true, null, 2, 2L, 1.0),
                fila(1, "P-001", "2026-11-10T10:00:00Z", "42.50"),
                fila(2, "P-001", "2026-11-11T10:00:00Z", "44.10"));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.ClaveDuplicada.class);
    }

    // ---------- anomalías excluyen filas (tolerancia 0) ----------

    @Test
    void celdaNullExcluyeFilaYAnomaliasExcedenTolerancia() {
        var res = resultado(recibo("COMPLETED", true, null, 1, 2L, 1.0),
                fila(1, "P-001", "2026-11-10T10:00:00Z", null));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.AnomaliasExcedenTolerancia.class);
        var a = (EvaluadorTicketPromedio.ResultadoEvaluacion.AnomaliasExcedenTolerancia) ev;
        assertEquals(1, a.rowsExcluded());
        assertEquals(List.of("MISSING_VALUE"), a.exclusionReasons());
    }

    @Test
    void valorVacioExcluyeFila() {
        var res = resultado(recibo("COMPLETED", true, null, 1, 1L, 1.0),
                fila(1, "", "2026-11-10T10:00:00Z", "42.50"));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.AnomaliasExcedenTolerancia.class);
    }

    @Test
    void literalNullExcluyeFila() {
        var res = resultado(recibo("COMPLETED", true, null, 1, 1L, 1.0),
                fila(1, "null", "2026-11-10T10:00:00Z", "42.50"));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.AnomaliasExcedenTolerancia.class);
    }

    @Test
    void fechaSinZonaExcluyeFila() {
        var res = resultado(recibo("COMPLETED", true, null, 1, 1L, 1.0),
                fila(1, "P-001", "2026-11-10", "42.50"));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.AnomaliasExcedenTolerancia.class);
    }

    @Test
    void montoInvalidoExcluyeFila() {
        var res = resultado(recibo("COMPLETED", true, null, 1, 1L, 1.0),
                fila(1, "P-001", "2026-11-10T10:00:00Z", "abc"));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.AnomaliasExcedenTolerancia.class);
    }

    @Test
    void estadoCeldaMissingExcluyeFila() {
        var res = resultado(recibo("COMPLETED", true, null, 1, 1L, 1.0),
                new LecturasApi.Fila(1, List.of(
                        new LecturasApi.Celda(F_ORDER, LecturasApi.EstadoCelda.MISSING, null),
                        new LecturasApi.Celda(F_FECHA, LecturasApi.EstadoCelda.VALUE, "2026-11-10T10:00:00Z"),
                        new LecturasApi.Celda(F_MONTO, LecturasApi.EstadoCelda.VALUE, "42.50"))));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.AnomaliasExcedenTolerancia.class);
    }

    // ---------- ventana semiabierta ----------

    @Test
    void ventanaIncluyeDesdeYExcluyeHasta() {
        var res = resultado(recibo("COMPLETED", true, null, 3, 3L, 1.0),
                fila(1, "P-001", "2026-11-10T10:00:00Z", "10.00"),
                fila(2, "P-002", "2026-11-11T10:00:00Z", "20.00"),
                fila(3, "P-003", "2026-11-12T10:00:00Z", "30.00"));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO,
                OffsetDateTime.parse("2026-11-10T00:00:00Z"),
                OffsetDateTime.parse("2026-11-12T00:00:00Z"));
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.Completada.class);
        var c = (EvaluadorTicketPromedio.ResultadoEvaluacion.Completada) ev;
        assertEquals(2, c.rowsEvaluated()); // P-001 y P-002; P-003 queda fuera (to exclusivo)
        assertEquals(new BigDecimal("15.00"), c.ticketPromedio());
    }

    @Test
    void bordeDesdeEsInclusivo() {
        var res = resultado(recibo("COMPLETED", true, null, 1, 1L, 1.0),
                fila(1, "P-001", "2026-11-10T10:00:00Z", "10.00"));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO,
                OffsetDateTime.parse("2026-11-10T10:00:00Z"),
                OffsetDateTime.parse("2026-11-11T00:00:00Z"));
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.Completada.class);
    }

    @Test
    void sinFilasEnVentanaDevuelveNoRowsInWindow() {
        var res = resultado(recibo("COMPLETED", true, null, 1, 1L, 1.0),
                fila(1, "P-001", "2026-11-10T10:00:00Z", "10.00"));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO,
                OffsetDateTime.parse("2026-11-20T00:00:00Z"),
                OffsetDateTime.parse("2026-11-21T00:00:00Z"));
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.SinFilasEnVentana.class);
    }

    // ---------- nulls de conteo ----------

    @Test
    void expectedRowsYCoverageRatioPuedenSerNulos() {
        var res = resultado(recibo("COMPLETED", true, null, 1, null, null),
                fila(1, "P-001", "2026-11-10T10:00:00Z", "10.00"));
        var ev = EvaluadorTicketPromedio.evaluar(res, F_ORDER, F_FECHA, F_MONTO, null, null);
        assertInstance(ev, EvaluadorTicketPromedio.ResultadoEvaluacion.Completada.class);
        var c = (EvaluadorTicketPromedio.ResultadoEvaluacion.Completada) ev;
        assertNull(c.expectedRows());
        assertNull(c.coverageRatio());
    }

    // ---------- util ----------

    private static void assertInstance(Object ev, Class<?> clazz) {
        if (!clazz.isInstance(ev)) {
            fail("Esperado " + clazz.getSimpleName() + " pero fue " + ev.getClass().getSimpleName());
        }
    }
}
