package org.dataanaliticsent.Calidad;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.dataanaliticsent.Calidad.Dominio.CsvParser;
import org.dataanaliticsent.Calidad.Dominio.FieldCompatibility;
import org.junit.jupiter.api.Test;
import static org.dataanaliticsent.Calidad.Dominio.CsvParser.ColumnType.*;
import static org.dataanaliticsent.Calidad.Dominio.QualityEngine.Kind.NUMBER_RANGE;
import static org.dataanaliticsent.Calidad.Dominio.QualityEngine.Kind.FIELD_EQUALS;
import static org.dataanaliticsent.Calidad.Dominio.QualityEngine.Kind.WITHIN_AGE;
import org.dataanaliticsent.Calidad.Dominio.QualityEngine.Kind;
import static org.junit.jupiter.api.Assertions.*;

class FieldCompatibilityTest {
    @Test void sugiereTiposSinConvertirIdentificadoresNiDescartarErrores() {
        String data = "id,edad,correo,fecha,codigo\n001,20,ana@example.test,2026-12-02T10:00:00Z,125\n002,21,invalido,no-es-fecha,126\n003,22,b@example.test,2026-12-02T10:00:00Z,127\n004,23,c@example.test,2026-12-02T10:00:00Z,128\n005,error,d@example.test,2026-12-02T10:00:00Z,129\n";
        var parsed = new CsvParser().parse(data.getBytes(StandardCharsets.UTF_8), "AUTO", 100, 10000);
        var types = FieldCompatibility.suggest(parsed);
        assertEquals(Map.of("id", TEXT, "edad", NUMBER, "correo", EMAIL, "fecha", DATE, "codigo", TEXT), types);
        var rows = parsed.input(types).rows();
        assertEquals("001", rows.getFirst().get("id"));
        assertEquals("error", rows.getLast().get("edad"));
        assertEquals("invalido", rows.get(1).get("correo"));
        assertEquals("no-es-fecha", rows.get(1).get("fecha"));
    }
    @Test void exigeTiposDeclaradosNoNombresAparentes() {
        var types = Map.of("edad", NUMBER, "correo", EMAIL, "fecha", DATE, "nombre", TEXT);
        FieldCompatibility.validate(NUMBER_RANGE, List.of("edad"), types);
        FieldCompatibility.validate(Kind.EMAIL, List.of("correo"), types);
        FieldCompatibility.validate(WITHIN_AGE, List.of("fecha"), types);
        assertThrows(IllegalArgumentException.class, () -> FieldCompatibility.validate(NUMBER_RANGE, List.of("correo"), types));
        assertThrows(IllegalArgumentException.class, () -> FieldCompatibility.validate(Kind.EMAIL, List.of("nombre"), types));
        assertThrows(IllegalArgumentException.class, () -> FieldCompatibility.validate(Kind.EMAIL, List.of("correo"), Map.of("correo", TEXT)));
        assertThrows(IllegalArgumentException.class, () -> FieldCompatibility.validate(WITHIN_AGE, List.of("edad"), types));
    }
    @Test void comparacionesYReferenciasRequierenTiposCompatibles() {
        var types = Map.of("edad", NUMBER, "total", NUMBER, "correo", EMAIL);
        FieldCompatibility.validate(FIELD_EQUALS, List.of("edad", "total"), types);
        assertThrows(IllegalArgumentException.class, () -> FieldCompatibility.validate(FIELD_EQUALS, List.of("edad", "correo"), types));
        assertThrows(IllegalArgumentException.class, () -> FieldCompatibility.sameType("edad", types, "id", Map.of("id", TEXT)));
    }
    @Test void valoresPermitidosNumericosNoAdmitenTexto() {
        FieldCompatibility.numericValues(List.of("1", "2.00", "-0.5"));
        assertThrows(IllegalArgumentException.class, () -> FieldCompatibility.numericValues(List.of("1", "activo")));
    }
}
