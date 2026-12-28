package org.dataanaliticsent.Calidad;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.dataanaliticsent.Calidad.Aplicacion.*;
import org.dataanaliticsent.Calidad.Dominio.*;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class Tc13InputAdapterTest {
    private final Tc13InputAdapter adapter = new Tc13InputAdapter();
    private final Instant at = Instant.parse("2026-12-18T15:00:00Z");
    private final List<String> names = List.of("id_cliente", "correo", "edad");
    private final List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    private QualityInputCatalog.Profile profile() {
        var fields = new LinkedHashMap<UUID, String>();
        for (int i = 0; i < ids.size(); i++) fields.put(ids.get(i), names.get(i));
        return new QualityInputCatalog.Profile(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "B3 derivado", fields,
                Map.of("id_cliente", CsvParser.ColumnType.TEXT, "correo", CsvParser.ColumnType.EMAIL, "edad", CsvParser.ColumnType.NUMBER));
    }
    private LecturasApi.Resultado result(QualityInputCatalog.Profile profile, boolean defects, boolean complete) {
        var records = new ArrayList<LecturasApi.Fila>();
        for (var row : B3Fixture.rows(defects)) {
            var cells = new ArrayList<LecturasApi.Celda>();
            for (int i = 0; i < ids.size(); i++) cells.add(new LecturasApi.Celda(ids.get(i), LecturasApi.EstadoCelda.VALUE, row.get(i)));
            records.add(new LecturasApi.Fila(records.size() + 1, cells));
        }
        var read = new LecturasApi.Recibo(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), profile.organization(), profile.project(), profile.source(), profile.asset(), profile.version(), ids, at,
                "live", complete ? "COMPLETED" : "FAILED", new LecturasApi.Alcance("FULL", complete, complete ? null : "ROW_LIMIT"), new LecturasApi.Conteos(20, 20L, 4000, 1.0), null, "raw_cells_v1");
        return new LecturasApi.Resultado(read, records);
    }
    @Test void dosEscenariosDerivadosCoincidenConTodosLosConteosYHallazgosDelOraculo() throws Exception {
        try (var stream = getClass().getResourceAsStream("/calidad/oraculo_b3.json")) {
            var oracle = new ObjectMapper().readTree(Objects.requireNonNull(stream));
            var definitions = new ArrayList<QualityEngine.Rule>();
            for (var rule : oracle.get("rules")) {
                var fields = new ArrayList<String>(); rule.get("fields").forEach(field -> fields.add(field.asText()));
                definitions.add(new QualityEngine.Rule(UUID.fromString(rule.get("rule_version_id").asText()), QualityEngine.Dimension.valueOf(rule.get("dimension").asText()), QualityEngine.Kind.valueOf(rule.get("kind").asText()), fields,
                        new BigDecimal(rule.get("threshold").asText()), new BigDecimal(rule.get("minimum_coverage").asText()), false, true,
                        rule.has("minimum") ? new BigDecimal(rule.get("minimum").asText()) : null, rule.has("maximum") ? new BigDecimal(rule.get("maximum").asText()) : null,
                        Set.of(), null, null, null, null, null, null));
            }
            for (boolean defects : List.of(false, true)) {
                var p = profile(); var input = adapter.adapt(p, result(p, defects, true));
                var actual = new QualityEngine().evaluate(input, definitions, at, Duration.ofSeconds(5));
                var expected = oracle.get("scenarios").get(defects ? "defectos" : "limpio");
                assertEquals(expected.get("quality_outcome").asText(), actual.qualityOutcome());
                for (int i = 0; i < actual.results().size(); i++) {
                    var r = actual.results().get(i); var e = expected.get("results").get(i);
                    assertEquals(e.get("rule_version_id").asText(), r.ruleVersionId().toString());
                    assertEquals(e.get("candidate_units").asLong(), r.candidateUnits());
                    assertEquals(e.get("numerator").asLong(), r.numerator()); assertEquals(e.get("denominator").asLong(), r.denominator());
                    assertEquals(new BigDecimal(e.get("value").asText()), r.value()); assertEquals(new BigDecimal(e.get("coverage").asText()), r.coverage());
                    assertEquals(e.get("compliance_state").asText(), r.complianceState());
                    assertEquals(e.get("findings").size(), r.findings().size());
                    for (int n = 0; n < r.findings().size(); n++) {
                        var finding = r.findings().get(n); var wanted = e.get("findings").get(n);
                        assertEquals(wanted.get("tc13_row_number").asLong(), finding.rowNumber());
                        assertEquals(wanted.get("field").asText(), finding.field()); assertEquals(wanted.get("code").asText(), finding.code());
                    }
                }
            }
        }
    }
    @Test void valorVacioSeConservaYElNumeroDecimalSeConvierteSinLimpiarErrores() {
        var p = profile(); var input = adapter.adapt(p, result(p, true, true));
        assertEquals("", input.rows().get(3).get("correo")); assertEquals("   ", input.rows().get(7).get("correo"));
        assertEquals(new BigDecimal("45.0"), input.rows().get(8).get("edad"));
        assertEquals("treinta", input.rows().get(16).get("edad")); assertEquals("", input.rows().get(18).get("edad"));
    }
    @Test void parcialSeRechazaSinEvaluar() {
        var p = profile(); var error = assertThrows(QualityProblem.class, () -> adapter.adapt(p, result(p, false, false)));
        assertEquals("INPUT_PARTIAL", error.code());
    }
    @Test void otroProyectoOVersionNoSeAcepta() {
        var p = profile(); assertEquals("INPUT_CONTRACT_INVALID", assertThrows(QualityProblem.class, () -> adapter.adapt(profile(), result(p, false, true))).code());
    }
    @Test void ordinalRepetidoOConHuecosEsErrorDeContrato() {
        var p = profile(); var result = result(p, false, true); var records = new ArrayList<>(result.records());
        records.set(1, new LecturasApi.Fila(1, records.get(1).values()));
        assertEquals("INPUT_CONTRACT_INVALID", assertThrows(QualityProblem.class, () -> adapter.adapt(p, new LecturasApi.Resultado(result.read(), records))).code());
    }
    @Test void estadoNullYMissingNoSeConfundenConTextoYParseErrorSeRechaza() {
        for (var state : List.of(LecturasApi.EstadoCelda.NULL, LecturasApi.EstadoCelda.MISSING, LecturasApi.EstadoCelda.PARSE_ERROR)) {
            var p = profile(); var result = result(p, false, true); var records = new ArrayList<>(result.records());
            var cells = new ArrayList<>(records.getFirst().values()); cells.set(1, new LecturasApi.Celda(ids.get(1), state, null)); records.set(0, new LecturasApi.Fila(1, cells));
            var changed = new LecturasApi.Resultado(result.read(), records);
            if (state == LecturasApi.EstadoCelda.PARSE_ERROR) assertThrows(QualityProblem.class, () -> adapter.adapt(p, changed));
            else assertNull(adapter.adapt(p, changed).rows().getFirst().get("correo"));
        }
        assertEquals("001", CsvParser.typedValue("001", CsvParser.ColumnType.TEXT));
    }
}
