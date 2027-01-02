package org.dataanaliticsent.analitica.evaluador;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi;

/**
 * Motor puro de evaluación de {@code TICKET_PROMEDIO} sobre {@code LecturasApi.Resultado}.
 * Sin dependencias de Spring, JDBC ni del contenedor: totalmente testable aisladamente.
 *
 * <p>Política Q07/Q08:
 * <ul>
 *   <li>Si la lectura TC13 falló o está incompleta ({@code FAILED} o {@code scope.complete=false})
 *       devuelve estado diagnóstico {@code partial} sin valor numérico.</li>
 *   <li>Si no hay filas, {@code empty} sin valor.</li>
 *   <li>Cada fila se valida celda a celda buscando por {@code field_id} (sin asumir orden en
 *       {@code values} ni índices del catálogo). Celdas NULL/MISSING/PARSE_ERROR, VALUE vacío/en
 *       blanco, literal "null", fecha sin zona o monto no parseable excluyen la fila con un motivo
 *       concreto ({@code MISSING_VALUE}, {@code INVALID_DATE}, {@code INVALID_AMOUNT},
 *       {@code PARSE_ERROR}).</li>
 *   <li>{@code order_id} se trata como String exacto (preserva ceros iniciales:
 *       {@code "001" != "1"}). Un duplicado invalida toda la evaluación con
 *       {@code DUPLICATE_KEY} (nunca deduplicar en silencio).</li>
 *   <li>Tolerancia 0: cualquier fila excluida ->
 *       {@code ANOMALOUS_ROWS_EXCEED_TOLERANCE}.</li>
 *   <li>Ventana semiabierta {@code [from, to)} sobre {@code order_date}. Ninguna fila válida en
 *       ventana -> {@code NO_ROWS_IN_WINDOW}.</li>
 *   <li>Cálculo oficial: {@code SUM(total_amount) / n} con {@code BigDecimal}, escala 2,
 *       {@code RoundingMode.HALF_UP}.</li>
 * </ul>
 */
public final class EvaluadorTicketPromedio {

    /** Umbral de negocio preparado para futuro; 0 = tolerancia cero a filas excluidas. */
    static final int MAX_EXCLUDED_ROWS_ALLOWED = 0;

    private static final int ESCALA_MONEDA = 2;

    /** Motivos concretos de exclusión de una fila. Son strings diagnósticos, nunca KPIs. */
    enum MotivoExclusion {
        MISSING_VALUE("MISSING_VALUE"),
        INVALID_DATE("INVALID_DATE"),
        INVALID_AMOUNT("INVALID_AMOUNT"),
        PARSE_ERROR("PARSE_ERROR");

        private final String codigo;

        MotivoExclusion(String codigo) {
            this.codigo = codigo;
        }

        public String codigo() {
            return codigo;
        }
    }

    private EvaluadorTicketPromedio() {
    }

    /**
     * Evalúa TICKET_PROMEDIO sobre el resultado de una lectura TC13.
     *
     * @param resultado        lectura ya ejecutada (no nula)
     * @param fieldOrderId     {@code field_id} de la celda {@code order_id}
     * @param fieldOrderDate   {@code field_id} de la celda {@code order_date}
     * @param fieldTotalAmount {@code field_id} de la celda {@code total_amount}
     * @param from             inicio de ventana semiabierta (inclusive), puede ser null
     * @param to               fin de ventana semiabierta (exclusive), puede ser null
     * @return resultado de evaluación nunca nulo
     */
    public static ResultadoEvaluacion evaluar(LecturasApi.Resultado resultado, UUID fieldOrderId,
            UUID fieldOrderDate, UUID fieldTotalAmount, OffsetDateTime from, OffsetDateTime to) {
        Objects.requireNonNull(resultado, "resultado no puede ser nulo");

        LecturasApi.Recibo recibo = resultado.read();
        List<LecturasApi.Fila> filas = resultado.records();

        // Lectura incompleta o fallida: estado diagnóstico sin valor.
        if (!estadoLecturaCompleta(recibo)) {
            return new ResultadoEvaluacion.Parcial(
                    recibo.read_id(), recibo.source_id(), recibo.metadata_version_id(),
                    recibo.scope() != null ? recibo.scope().partial_reason() : null,
                    conteoEsperado(recibo), cobertura(recibo));
        }

        // Sin filas: entrada vacía.
        if (filas == null || filas.isEmpty()) {
            return new ResultadoEvaluacion.Vacia(
                    recibo.read_id(), recibo.source_id(), recibo.metadata_version_id(),
                    conteoEsperado(recibo), cobertura(recibo));
        }

        // Procesar fila por fila, buscando celdas por field_id (sin asumir orden).
        List<FilaValida> validas = new ArrayList<>();
        List<String> motivosExclusion = new ArrayList<>();
        int filasExcluidas = 0;
        LinkedHashSet<String> orderIdsVistos = new LinkedHashSet<>();
        boolean claveDuplicada = false;

        for (LecturasApi.Fila fila : filas) {
            if (claveDuplicada) {
                break;
            }
            List<LecturasApi.Celda> celdas = fila.values();
            CeldaLeida orderId = leerCelda(celdas, fieldOrderId);
            CeldaLeida fecha = leerCelda(celdas, fieldOrderDate);
            CeldaLeida monto = leerCelda(celdas, fieldTotalAmount);

            MotivoExclusion motivo = validarFila(orderId, fecha, monto);
            if (motivo != null) {
                filasExcluidas++;
                motivosExclusion.add(motivo.codigo());
                continue;
            }

            String orderIdStr = orderId.valor();
            if (!orderIdsVistos.add(orderIdStr)) {
                claveDuplicada = true;
                break;
            }
            validas.add(new FilaValida(orderIdStr, fecha.instant(),
                    new BigDecimal(monto.valor().trim())));
        }

        // Duplicado de clave: invalida toda la evaluación.
        if (claveDuplicada) {
            return new ResultadoEvaluacion.ClaveDuplicada(
                    recibo.read_id(), recibo.source_id(), recibo.metadata_version_id(),
                    conteoEsperado(recibo), cobertura(recibo));
        }

        // Tolerancia cero: cualquier fila excluida invalida la evaluación.
        if (filasExcluidas > MAX_EXCLUDED_ROWS_ALLOWED) {
            return new ResultadoEvaluacion.AnomaliasExcedenTolerancia(
                    recibo.read_id(), recibo.source_id(), recibo.metadata_version_id(),
                    filasExcluidas, motivosExclusion, conteoEsperado(recibo), cobertura(recibo));
        }

        // Ventana: ninguna fila válida dentro de [from, to).
        List<FilaValida> enVentana = filtrarVentana(validas, from, to);
        if (enVentana.isEmpty()) {
            return new ResultadoEvaluacion.SinFilasEnVentana(
                    recibo.read_id(), recibo.source_id(), recibo.metadata_version_id(),
                    conteoEsperado(recibo), cobertura(recibo));
        }

        // Cálculo oficial: SUM / n, escala 2, HALF_UP.
        BigDecimal suma = enVentana.stream()
                .map(f -> f.monto())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal promedio = suma.divide(BigDecimal.valueOf(enVentana.size()), ESCALA_MONEDA,
                RoundingMode.HALF_UP);

        return new ResultadoEvaluacion.Completada(
                recibo.read_id(), recibo.source_id(), recibo.metadata_version_id(),
                enVentana.size(), promedio, conteoEsperado(recibo), cobertura(recibo));
    }

    private static boolean estadoLecturaCompleta(LecturasApi.Recibo recibo) {
        if (recibo.execution_state() != null && !"COMPLETED".equalsIgnoreCase(recibo.execution_state())) {
            return false;
        }
        return recibo.scope() == null || recibo.scope().complete();
    }

    private static Long conteoEsperado(LecturasApi.Recibo recibo) {
        return recibo.counts() != null ? recibo.counts().expected_rows() : null;
    }

    private static Double cobertura(LecturasApi.Recibo recibo) {
        return recibo.counts() != null ? recibo.counts().coverage_ratio() : null;
    }

    /**
     * Busca la celda cuyo {@code field_id} coincida con el buscado, sin asumir orden en la lista.
     * Devuelve un {@code CeldaLeida} con {@code parseError} indicando si el valor crudo no pudo
     * interpretarse como fecha cuando era esperado.
     */
    private static CeldaLeida leerCelda(List<LecturasApi.Celda> celdas, UUID fieldIdBuscado) {
        if (celdas == null) {
            return new CeldaLeida(null, null, null, false);
        }
        for (LecturasApi.Celda c : celdas) {
            if (c.field_id() != null && c.field_id().equals(fieldIdBuscado)) {
                Instant instante = null;
                boolean parseError = false;
                if (c.state() == LecturasApi.EstadoCelda.VALUE && c.raw_value() != null) {
                    try {
                        instante = OffsetDateTime.parse(c.raw_value().trim()).toInstant();
                    } catch (Exception ignored) {
                        parseError = true;
                    }
                }
                return new CeldaLeida(c.raw_value(), c.state(), instante, parseError);
            }
        }
        return new CeldaLeida(null, null, null, false);
    }

    private static MotivoExclusion validarFila(CeldaLeida orderId, CeldaLeida fecha,
            CeldaLeida monto) {
        // order_id obligatorio, no en blanco y no literal "null".
        if (orderId == null || !celdaUtilizable(orderId)) {
            return MotivoExclusion.MISSING_VALUE;
        }
        String orderIdStr = orderId.valor().trim();
        if (orderIdStr.isEmpty() || "null".equalsIgnoreCase(orderIdStr)) {
            return MotivoExclusion.MISSING_VALUE;
        }

        // order_date: debe parsear como OffsetDateTime ISO-8601 con zona.
        if (fecha == null || !celdaUtilizable(fecha)) {
            return MotivoExclusion.MISSING_VALUE;
        }
        if (fecha.instant() == null) {
            return fecha.parseError() ? MotivoExclusion.PARSE_ERROR
                    : MotivoExclusion.INVALID_DATE;
        }

        // total_amount: BigDecimal válido.
        if (monto == null || !celdaUtilizable(monto)) {
            return MotivoExclusion.MISSING_VALUE;
        }
        try {
            new BigDecimal(monto.valor().trim());
        } catch (NumberFormatException e) {
            return MotivoExclusion.INVALID_AMOUNT;
        }

        return null;
    }

    private static boolean celdaUtilizable(CeldaLeida celda) {
        if (celda == null || celda.state() == null) {
            return false;
        }
        if (celda.state() != LecturasApi.EstadoCelda.VALUE) {
            return false;
        }
        return celda.valor() != null && !celda.valor().trim().isEmpty()
                && !"null".equalsIgnoreCase(celda.valor().trim());
    }

    private static List<FilaValida> filtrarVentana(List<FilaValida> validas, OffsetDateTime from,
            OffsetDateTime to) {
        if (from == null && to == null) {
            return validas;
        }
        Instant desde = from == null ? null : from.toInstant();
        Instant hasta = to == null ? null : to.toInstant();
        List<FilaValida> enVentana = new ArrayList<>();
        for (FilaValida fila : validas) {
            Instant instante = fila.orderDate();
            if (desde != null && instante.isBefore(desde)) {
                continue;
            }
            if (hasta != null && !instante.isBefore(hasta)) {
                continue;
            }
            enVentana.add(fila);
        }
        return enVentana;
    }

    /** Lectura ligera de una celda encontrada por field_id. */
    private record CeldaLeida(String valor, LecturasApi.EstadoCelda state, Instant instant,
            boolean parseError) {
    }

    /** Fila válida para el cálculo. */
    private record FilaValida(String orderId, Instant orderDate, BigDecimal monto) {
    }

    /** Resultado de la evaluación de TICKET_PROMEDIO. */
    public sealed interface ResultadoEvaluacion permits
            ResultadoEvaluacion.Completada, ResultadoEvaluacion.Parcial,
            ResultadoEvaluacion.Vacia, ResultadoEvaluacion.CamposFaltantes,
            ResultadoEvaluacion.ClaveDuplicada,
            ResultadoEvaluacion.AnomaliasExcedenTolerancia,
            ResultadoEvaluacion.SinFilasEnVentana {

        UUID readId();
        UUID sourceId();
        UUID metadataVersionId();

        record Completada(UUID readId, UUID sourceId, UUID metadataVersionId,
                int rowsEvaluated, BigDecimal ticketPromedio, Long expectedRows,
                Double coverageRatio) implements ResultadoEvaluacion {
        }

        record Parcial(UUID readId, UUID sourceId, UUID metadataVersionId,
                String reason, Long expectedRows, Double coverageRatio)
                implements ResultadoEvaluacion {
        }

        record Vacia(UUID readId, UUID sourceId, UUID metadataVersionId,
                Long expectedRows, Double coverageRatio) implements ResultadoEvaluacion {
        }

        record CamposFaltantes(UUID readId, UUID sourceId, UUID metadataVersionId,
                Long expectedRows, Double coverageRatio) implements ResultadoEvaluacion {
        }

        record ClaveDuplicada(UUID readId, UUID sourceId, UUID metadataVersionId,
                Long expectedRows, Double coverageRatio) implements ResultadoEvaluacion {
        }

        record AnomaliasExcedenTolerancia(UUID readId, UUID sourceId, UUID metadataVersionId,
                int rowsExcluded, List<String> exclusionReasons, Long expectedRows,
                Double coverageRatio) implements ResultadoEvaluacion {
        }

        record SinFilasEnVentana(UUID readId, UUID sourceId, UUID metadataVersionId,
                Long expectedRows, Double coverageRatio) implements ResultadoEvaluacion {
        }
    }
}
