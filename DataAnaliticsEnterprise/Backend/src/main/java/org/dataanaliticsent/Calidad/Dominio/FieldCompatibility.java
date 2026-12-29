package org.dataanaliticsent.Calidad.Dominio;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import static org.dataanaliticsent.Calidad.Dominio.CsvParser.ColumnType;

/** Tipos declarados y sugerencias; nunca descarta celdas incorrectas. */
public final class FieldCompatibility {
    private FieldCompatibility() { }

    private static String name(String field) {
        return Normalizer.normalize(field, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
    }
    public static ColumnType effective(String field, Map<String, ?> types) {
        return ColumnType.valueOf(types.get(field) == null ? "TEXT" : types.get(field).toString());
    }
    public static ColumnType semanticType(String field) {
        String normalized = name(field);
        if (normalized.matches(".*(?:^|_)(?:correo|email|e_mail|mail)(?:_|$).*")) return ColumnType.EMAIL;
        if (normalized.matches(".*(?:^|_)(?:fecha|date|timestamp|actualizado)(?:_|$).*") || normalized.matches("(?:created|updated)_at")) return ColumnType.DATE;
        if (normalized.matches("(?:edad|age)(?:_.*)?")) return ColumnType.NUMBER;
        return ColumnType.TEXT;
    }
    public static Map<String, ColumnType> suggest(CsvParser.Parsed csv) {
        var result = new LinkedHashMap<String, ColumnType>();
        for (int column = 0; column < csv.headers().size(); column++) {
            String field = csv.headers().get(column);
            ColumnType type = semanticType(field);
            if (type == ColumnType.TEXT) {
                int populated = 0, numbers = 0, emails = 0, dates = 0;
                boolean identifier = name(field).matches(".*(?:^|_)(?:id|codigo|code|cedula|telefono|phone|postal)(?:_|$).*");
                for (var row : csv.records()) {
                    String value = row.get(column);
                    if (value.isBlank()) continue;
                    populated++;
                    if (value.matches("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]{1,3})?")) numbers++;
                    if (value.matches("[+-]?0[0-9]+")) identifier = true;
                    if (value.contains("@")) emails++;
                    try { Instant.parse(value); dates++; } catch (RuntimeException ignored) { }
                }
                if (populated > 0) {
                    if (emails * 5 >= populated * 4) type = ColumnType.EMAIL;
                    else if (dates * 5 >= populated * 4) type = ColumnType.DATE;
                    else if (!identifier && numbers * 5 >= populated * 4) type = ColumnType.NUMBER;
                }
            }
            result.put(field, type);
        }
        return result;
    }
    public static void validate(QualityEngine.Kind kind, List<String> fields, Map<String, ?> types) {
        ColumnType expected = switch (kind) {
            case NUMBER_RANGE -> ColumnType.NUMBER;
            case EMAIL -> ColumnType.EMAIL;
            case WITHIN_AGE -> ColumnType.DATE;
            default -> null;
        };
        if (expected != null && fields.stream().anyMatch(field -> effective(field, types) != expected))
            throw new IllegalArgumentException("Selecciona un campo de tipo " + expected + " para esta regla. Revisa los tipos del CSV.");
        if (kind == QualityEngine.Kind.FIELD_EQUALS && fields.size() == 2) sameType(fields.getFirst(), types, fields.getLast(), types);
    }
    public static void sameType(String first, Map<String, ?> firstTypes, String second, Map<String, ?> secondTypes) {
        if (effective(first, firstTypes) != effective(second, secondTypes))
            throw new IllegalArgumentException("Los campos comparados deben tener tipos compatibles.");
    }
    public static void numericValues(List<String> values) {
        try { for (String value : values) new BigDecimal(value); }
        catch (NumberFormatException invalid) { throw new IllegalArgumentException("Los valores permitidos de un campo numérico deben ser números."); }
    }
}
