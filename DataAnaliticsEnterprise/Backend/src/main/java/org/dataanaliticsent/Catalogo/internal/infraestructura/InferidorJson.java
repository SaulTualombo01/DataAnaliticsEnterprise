package org.dataanaliticsent.Catalogo.internal.infraestructura;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.dataanaliticsent.Catalogo.JsonException;
import org.dataanaliticsent.Catalogo.internal.dominio.CampoDatos.TipoLogico;
import org.dataanaliticsent.Catalogo.internal.dominio.EsquemaJson;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.json.JsonFactory;
import static org.dataanaliticsent.Catalogo.JsonException.Codigo.*;

/**
 * Infiere rutas y tipos de una colección de objetos JSON en streaming; no retiene ni devuelve valores.
 * Las rutas son JSON Pointer relativos al registro, con "*" para los elementos de un arreglo.
 */
public final class InferidorJson {
    public static final int MAX_RECORDS = 1000, MAX_FIELDS = 256, MAX_DEPTH = 16, MAX_NAME = 200, MAX_PATH = 1000, MAX_POINTER = 500;
    private static final int MAX_FECHA = 40, MAX_ANIDAMIENTO_DOCUMENTO = 64;
    private static final JsonFactory FACTORY = JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(MAX_ANIDAMIENTO_DOCUMENTO).build()).build();

    private enum Clase { STRING, INTEGER, NUMBER, BOOLEAN, OBJECT, ARRAY }

    private static final class Nodo {
        final String name, path;
        final Set<Clase> clases = EnumSet.noneOf(Clase.class);
        final Map<String, Nodo> hijos = new LinkedHashMap<>();
        Nodo elemento;
        TipoLogico texto;
        int apariciones, nulos, objetos;
        Nodo(String name, String path) { this.name = name; this.path = path; }
    }

    private final Nodo registro = new Nodo("", "");
    private int campos, registros;
    private boolean completo = true;

    private InferidorJson() { }

    /** Valida un JSON Pointer (RFC 6901) y devuelve sus segmentos; "" es la raíz. */
    public static List<String> puntero(String pointer) {
        if (pointer == null || pointer.length() > MAX_POINTER || !(pointer.isEmpty() || pointer.startsWith("/"))
                || noAlmacenable(pointer) || pointer.replace("~0", "").replace("~1", "").indexOf('~') >= 0) throw new JsonException(INVALID);
        if (pointer.isEmpty()) return List.of();
        return List.of(pointer.substring(1).split("/", -1)).stream().map(s -> s.replace("~1", "/").replace("~0", "~")).toList();
    }

    public static EsquemaJson analizar(char[] contenido, int inicio, int largo, String pointer) {
        var segmentos = puntero(pointer);
        var inferidor = new InferidorJson();
        try (var parser = FACTORY.createParser(ObjectReadContext.empty(), contenido, inicio, largo)) {
            if (parser.nextToken() == null) throw new JsonException(INVALID);
            inferidor.localizar(parser, segmentos, 0);
            if (parser.nextToken() != null) throw new JsonException(INVALID);
        } catch (StreamConstraintsException e) { throw new JsonException(LIMIT_EXCEEDED);
        } catch (JacksonException e) { throw new JsonException(INVALID); }
        if (inferidor.campos == 0) throw new JsonException(EMPTY);
        var resultado = new ArrayList<EsquemaJson.Campo>();
        inferidor.volcar(inferidor.registro, resultado);
        return new EsquemaJson(resultado, inferidor.registros, inferidor.completo);
    }

    private void localizar(JsonParser p, List<String> segmentos, int nivel) {
        if (nivel == segmentos.size()) { leerRegistros(p); return; }
        if (p.currentToken() != JsonToken.START_OBJECT) throw new JsonException(POINTER_NOT_FOUND);
        boolean encontrado = false;
        while (p.nextToken() != JsonToken.END_OBJECT) {
            boolean coincide = p.currentName().equals(segmentos.get(nivel));
            p.nextToken();
            if (coincide) { encontrado = true; localizar(p, segmentos, nivel + 1); }
            else p.skipChildren();
        }
        if (!encontrado) throw new JsonException(POINTER_NOT_FOUND);
    }

    private void leerRegistros(JsonParser p) {
        if (p.currentToken() == JsonToken.START_OBJECT) { registros = 1; leerObjeto(p, registro, 1); return; }
        if (p.currentToken() != JsonToken.START_ARRAY) throw new JsonException(RECORDS_UNSUPPORTED);
        while (p.nextToken() != JsonToken.END_ARRAY) {
            if (p.currentToken() != JsonToken.START_OBJECT) throw new JsonException(RECORDS_UNSUPPORTED);
            if (registros == MAX_RECORDS) { completo = false; p.skipChildren(); }
            else { registros++; leerObjeto(p, registro, 1); }
        }
    }

    private void leerObjeto(JsonParser p, Nodo nodo, int nivel) {
        nodo.objetos++;
        while (p.nextToken() != JsonToken.END_OBJECT) {
            String clave = p.currentName();
            Nodo hijo = nodo.hijos.get(clave);
            if (hijo == null) nodo.hijos.put(clave, hijo = crear(nodo, clave, nivel));
            p.nextToken();
            observar(p, hijo, nivel);
        }
    }

    private Nodo crear(Nodo padre, String clave, int nivel) {
        String path = padre.path + "/" + segmento(clave);
        if (++campos > MAX_FIELDS || nivel > MAX_DEPTH || clave.length() > MAX_NAME || path.length() > MAX_PATH) throw new JsonException(LIMIT_EXCEEDED);
        if (clave.isBlank() || noAlmacenable(clave)) throw new JsonException(RECORDS_UNSUPPORTED);
        return new Nodo(clave, path);
    }

    private void observar(JsonParser p, Nodo nodo, int nivel) {
        nodo.apariciones++;
        switch (p.currentToken()) {
            case VALUE_NULL -> nodo.nulos++;
            case VALUE_TRUE, VALUE_FALSE -> nodo.clases.add(Clase.BOOLEAN);
            case VALUE_NUMBER_INT -> nodo.clases.add(p.getNumberType() == JsonParser.NumberType.BIG_INTEGER ? Clase.NUMBER : Clase.INTEGER);
            case VALUE_NUMBER_FLOAT -> nodo.clases.add(Clase.NUMBER);
            case VALUE_STRING -> {
                TipoLogico tipo = p.getStringLength() > MAX_FECHA ? TipoLogico.STRING : texto(p.getString());
                nodo.texto = nodo.texto == null || nodo.texto == tipo ? tipo : TipoLogico.STRING;
                nodo.clases.add(Clase.STRING);
            }
            case START_OBJECT -> { nodo.clases.add(Clase.OBJECT); leerObjeto(p, nodo, nivel + 1); }
            case START_ARRAY -> {
                if (nivel >= MAX_DEPTH) throw new JsonException(LIMIT_EXCEEDED);
                nodo.clases.add(Clase.ARRAY);
                if (nodo.elemento == null) nodo.elemento = new Nodo("*", nodo.path + "/*");
                while (p.nextToken() != JsonToken.END_ARRAY) observar(p, nodo.elemento, nivel + 1);
            }
            default -> throw new JsonException(INVALID);
        }
    }

    private void volcar(Nodo padre, List<EsquemaJson.Campo> resultado) {
        for (Nodo n : padre.hijos.values()) {
            Boolean nullable = n.nulos > 0 || n.apariciones < padre.objetos ? Boolean.TRUE : completo ? Boolean.FALSE : null;
            resultado.add(new EsquemaJson.Campo(n.name, n.path, "json:" + nativo(n), logico(n), nullable));
            volcar(n, resultado);
        }
        if (padre.elemento != null) volcar(padre.elemento, resultado);
    }

    private static TipoLogico logico(Nodo n) {
        var clases = clases(n);
        if (clases.isEmpty()) return TipoLogico.UNKNOWN;
        if (clases.size() > 1) return TipoLogico.MIXED;
        return switch (clases.iterator().next()) {
            case STRING -> n.texto;
            case INTEGER -> TipoLogico.INTEGER;
            case NUMBER -> TipoLogico.NUMBER;
            case BOOLEAN -> TipoLogico.BOOLEAN;
            case OBJECT -> TipoLogico.OBJECT;
            case ARRAY -> TipoLogico.ARRAY;
        };
    }

    private static String nativo(Nodo n) {
        String tipos = clases(n).stream().map(c -> c == Clase.ARRAY ? "array<" + elemento(n.elemento) + ">" : c.name().toLowerCase(java.util.Locale.ROOT))
            .collect(Collectors.joining("|"));
        return tipos.isEmpty() ? "null" : tipos;
    }

    private static String elemento(Nodo e) {
        if (e.apariciones == 0) return "unknown";
        return e.nulos > 0 && !e.clases.isEmpty() ? nativo(e) + "|null" : nativo(e);
    }

    private static Set<Clase> clases(Nodo n) {
        if (!n.clases.contains(Clase.NUMBER)) return n.clases;
        var clases = EnumSet.copyOf(n.clases);
        clases.remove(Clase.INTEGER);
        return clases;
    }

    /** Escapa según RFC 6901; una clave literal "*" se escribe "~2" para no confundirla con un elemento de arreglo. */
    private static String segmento(String clave) {
        return clave.equals("*") ? "~2" : clave.replace("~", "~0").replace("/", "~1");
    }

    private static boolean noAlmacenable(String s) {
        return s.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.SURROGATE);
    }

    private static TipoLogico texto(String v) {
        try { LocalDate.parse(v); return TipoLogico.DATE; } catch (DateTimeParseException noEsFecha) { /* siguiente formato */ }
        try { OffsetDateTime.parse(v); return TipoLogico.DATETIME; } catch (DateTimeParseException noEsFechaHora) { return TipoLogico.STRING; }
    }
}
