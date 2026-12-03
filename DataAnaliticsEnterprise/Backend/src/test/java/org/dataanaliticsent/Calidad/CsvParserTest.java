package org.dataanaliticsent.Calidad;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.dataanaliticsent.Calidad.Dominio.CsvParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CsvParserTest {
    private final CsvParser parser = new CsvParser();
    @Test void conservaComillasSaltosFisicosYErroresDeTipo() {
        var csv = parser.parse("id,nombre,edad\r\n001,\"Ana\r\nMaría\",20\r\n002,\"Luis \"\"L\"\"\",veinte\r\n".getBytes(StandardCharsets.UTF_8), "AUTO", 10000, 10485760);
        assertEquals(java.util.List.of(2L, 4L), csv.lineNumbers());
        var input = csv.input(Map.of("edad", CsvParser.ColumnType.NUMBER));
        assertEquals("001", input.rows().getFirst().get("id"));
        assertEquals(new java.math.BigDecimal("20"), input.rows().getFirst().get("edad"));
        assertEquals("veinte", input.rows().getLast().get("edad"));
        assertEquals("Ana\r\nMaría", input.rows().getFirst().get("nombre"));
    }
    @Test void rechazaEncabezadosDuplicadosFilasIncompletasYUtf8Invalido() {
        for (String csv : java.util.List.of("id,id\n1,2", "id,nombre\n1", "id\n\"sin cierre")) {
            assertThrows(IllegalArgumentException.class, () -> parser.parse(csv.getBytes(StandardCharsets.UTF_8), "AUTO", 10000, 10485760));
        }
        assertThrows(IllegalArgumentException.class, () -> parser.parse(new byte[]{(byte) 0xc3, 0x28}, "AUTO", 10000, 10485760));
    }
    @Test void aplicaLosLimitesAntesDeAceptarLaEntrada() {
        assertThrows(CsvParser.LimitException.class, () -> parser.parse("id\n1\n2".getBytes(StandardCharsets.UTF_8), "AUTO", 1, 10485760));
        assertThrows(CsvParser.LimitException.class, () -> parser.parse("id\n1".getBytes(StandardCharsets.UTF_8), "AUTO", 10, 2));
    }
}
