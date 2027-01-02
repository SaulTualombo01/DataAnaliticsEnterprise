package org.dataanaliticsent.Catalogo.internal.infraestructura;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.dataanaliticsent.Catalogo.JsonException;
import org.dataanaliticsent.Catalogo.internal.dominio.EsquemaJson;
import org.junit.jupiter.api.Test;
import static org.dataanaliticsent.Catalogo.JsonException.Codigo.*;
import static org.dataanaliticsent.Catalogo.internal.dominio.CampoDatos.TipoLogico.*;
import static org.junit.jupiter.api.Assertions.*;

class InferidorJsonTests {
    private static EsquemaJson inferir(String json, String pointer) { return InferidorJson.analizar(json.toCharArray(), 0, json.length(), pointer); }
    private static EsquemaJson inferir(String json) { return inferir(json, ""); }
    private static EsquemaJson.Campo campo(EsquemaJson s, String path) { return s.campos().stream().filter(c -> c.path().equals(path)).findFirst().orElseThrow(); }
    private static List<String> rutas(EsquemaJson s) { return s.campos().stream().map(EsquemaJson.Campo::path).toList(); }
    private static void rechaza(JsonException.Codigo codigo, String json, String pointer) {
        var e = assertThrows(JsonException.class, () -> inferir(json, pointer), json);
        assertEquals(codigo, e.codigo(), json);
        assertNull(e.getCause());
    }

    @Test void tiposEscalaresYFechasSinConvertirTextosNumericos() {
        var s = inferir("""
            [{"id":1,"total":1,"ok":true,"dia":"2027-01-02","hora":"2027-01-02T10:00:00Z","codigo":"001","fecha_mixta":"2027-01-02","grande":9223372036854775808},
             {"id":2,"total":2.5,"ok":false,"dia":"2027-01-03","hora":"2027-01-02T10:00:00-05:00","codigo":"002","fecha_mixta":"pendiente","grande":1}]
            """);
        assertEquals(List.of(INTEGER, NUMBER, BOOLEAN, DATE, DATETIME, STRING, STRING, NUMBER), s.campos().stream().map(EsquemaJson.Campo::type).toList());
        assertEquals("json:number", campo(s, "/total").nativeType());
        assertEquals("json:string", campo(s, "/dia").nativeType());
        assertTrue(s.campos().stream().allMatch(c -> Boolean.FALSE.equals(c.nullable())));
        assertEquals(2, s.sampledRecords());
        assertTrue(s.sampleComplete());
    }

    @Test void objetosYArreglosAnidadosGeneranRutasEnPreorden() {
        var s = inferir("""
            {"data":{"pedidos":[
              {"id":1,"cliente":{"nombre":"A","dir":{"ciudad":"Quito"}},"items":[{"sku":"a","qty":1},{"sku":"b"}],"tags":["x",null],"matriz":[[1,2.5],[]],"vacio":[]},
              {"id":2,"cliente":{"nombre":"B"},"items":[],"tags":[],"matriz":[],"vacio":[]}]},"meta":{"total":2}}
            """, "/data/pedidos");
        assertEquals(List.of("/id", "/cliente", "/cliente/nombre", "/cliente/dir", "/cliente/dir/ciudad", "/items", "/items/*/sku", "/items/*/qty",
            "/tags", "/matriz", "/vacio"), rutas(s));
        assertEquals(OBJECT, campo(s, "/cliente").type());
        assertEquals("ciudad", campo(s, "/cliente/dir/ciudad").name());
        assertEquals("json:array<object>", campo(s, "/items").nativeType());
        assertEquals(ARRAY, campo(s, "/items").type());
        assertEquals("json:array<string|null>", campo(s, "/tags").nativeType());
        assertEquals("json:array<array<number>>", campo(s, "/matriz").nativeType());
        assertEquals("json:array<unknown>", campo(s, "/vacio").nativeType());
        assertEquals(true, campo(s, "/cliente/dir").nullable());
        assertEquals(false, campo(s, "/cliente/dir/ciudad").nullable());
        assertEquals(false, campo(s, "/items/*/sku").nullable());
        assertEquals(true, campo(s, "/items/*/qty").nullable());
    }

    @Test void mixtosNulosYAusentesSeDistinguen() {
        var s = inferir("""
            [{"valor":1,"nulo":null,"mixto":{"a":1},"lista":[1,"x",{"b":true}]},
             {"valor":"uno","nulo":null,"mixto":"texto","lista":[],"tardio":1}]
            """);
        assertEquals(MIXED, campo(s, "/valor").type());
        assertEquals("json:string|integer", campo(s, "/valor").nativeType());
        assertEquals(UNKNOWN, campo(s, "/nulo").type());
        assertEquals("json:null", campo(s, "/nulo").nativeType());
        assertEquals(true, campo(s, "/nulo").nullable());
        assertEquals("json:string|object", campo(s, "/mixto").nativeType());
        assertEquals(INTEGER, campo(s, "/mixto/a").type());
        assertEquals("json:array<string|integer|object>", campo(s, "/lista").nativeType());
        assertEquals(BOOLEAN, campo(s, "/lista/*/b").type());
        assertEquals(true, campo(s, "/tardio").nullable());
    }

    @Test void unObjetoUnicoEsUnRegistro() {
        var s = inferir("{\"nombre\":\"demo\",\"activo\":true}");
        assertEquals(1, s.sampledRecords());
        assertEquals(List.of("/nombre", "/activo"), rutas(s));
    }

    @Test void clavesEspecialesSeEscapanSinColisionar() {
        var s = inferir("[{\"a/b\":1,\"c~d\":2,\"x\":{\"*\":{\"k\":1}}},{\"x\":[{\"k\":\"t\"}]}]");
        assertEquals(List.of("/a~1b", "/c~0d", "/x", "/x/~2", "/x/~2/k", "/x/*/k"), rutas(s));
        assertEquals("*", campo(s, "/x/~2").name());
        assertEquals(1, inferir("{\"a/b\":{\"~\":[{\"id\":1}]}}", "/a~1b/~0").sampledRecords());
    }

    @Test void muestraAcotadaNoAfirmaNoNulabilidadPeroValidaTodoElDocumento() {
        String mil = IntStream.range(0, 1000).mapToObj(i -> "{\"id\":" + i + "}").collect(Collectors.joining(","));
        assertTrue(inferir("[" + mil + "]").sampleComplete());
        var s = inferir("[" + mil + ",{\"id\":\"texto\",\"otro\":1}]");
        assertEquals(1000, s.sampledRecords());
        assertFalse(s.sampleComplete());
        assertEquals(List.of("/id"), rutas(s));
        assertEquals(INTEGER, campo(s, "/id").type());
        assertNull(campo(s, "/id").nullable());
        rechaza(RECORDS_UNSUPPORTED, "[" + mil + ",7]", "");
        rechaza(INVALID, "[" + mil + ",{\"id\":}]", "");
    }

    @Test void rechazaDocumentosInvalidosYJsonLines() {
        for (String json : List.of("", "  ", "{", "[{\"a\":1},]", "[{\"a\":1,\"a\":2}]", "[{'a':1}]", "[{\"a\":NaN}]", "{\"a\":1}\n{\"a\":2}", "[{\"a\":1}] x", "// c\n[{\"a\":1}]"))
            rechaza(INVALID, json, "");
        rechaza(INVALID, "{\"meta\":{\"x\":1,\"x\":2},\"r\":[{\"a\":1}]}", "/r");
    }

    @Test void rechazaColeccionesIncompatiblesOVacias() {
        for (String json : List.of("7", "\"texto\"", "null", "[1,2]", "[[1]]", "[{\"a\":1},null]", "[{\"\":1}]", "[{\"a\\u0000\":1}]", "[{\"\\ud800\":1}]"))
            rechaza(RECORDS_UNSUPPORTED, json, "");
        for (String json : List.of("[]", "{}", "[{},{}]")) rechaza(EMPTY, json, "");
        rechaza(POINTER_NOT_FOUND, "{\"data\":[{\"a\":1}]}", "/items");
        rechaza(POINTER_NOT_FOUND, "{\"data\":[{\"a\":1}]}", "/data/0");
        for (String pointer : List.of("data", "/a~2", "/a~", "/a\n", "/" + "x".repeat(500))) rechaza(INVALID, "{\"data\":[{\"a\":1}]}", pointer);
    }

    @Test void limitesDeCamposProfundidadYNombres() {
        String campos256 = IntStream.range(0, 256).mapToObj(i -> "\"c" + i + "\":1").collect(Collectors.joining(","));
        assertEquals(256, inferir("[{" + campos256 + "}]").campos().size());
        rechaza(LIMIT_EXCEEDED, "[{" + campos256 + "},{\"otro\":1}]", "");
        assertEquals(16, inferir("{\"a\":".repeat(16) + "1" + "}".repeat(16)).campos().size());
        rechaza(LIMIT_EXCEEDED, "{\"a\":".repeat(17) + "1" + "}".repeat(17), "");
        assertEquals(ARRAY, campo(inferir("{\"a\":" + "[".repeat(15) + "]".repeat(15) + "}"), "/a").type());
        rechaza(LIMIT_EXCEEDED, "{\"a\":" + "[".repeat(16) + "]".repeat(16) + "}", "");
        rechaza(LIMIT_EXCEEDED, "{\"r\":[{\"a\":1}],\"z\":" + "[".repeat(70) + "]".repeat(70) + "}", "/r");
        rechaza(LIMIT_EXCEEDED, "{\"" + "n".repeat(201) + "\":1}", "");
        rechaza(LIMIT_EXCEEDED, ("{\"" + "n".repeat(200) + "\":").repeat(5) + "1" + "}".repeat(5), "");
    }
}
