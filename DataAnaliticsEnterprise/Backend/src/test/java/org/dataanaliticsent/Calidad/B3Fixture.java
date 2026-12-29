package org.dataanaliticsent.Calidad;

import java.util.*;
import java.util.stream.IntStream;

/** Datos derivados para pruebas; no sustituyen los CSV originales ni verifican sus SHA-256. */
final class B3Fixture {
    private B3Fixture() { }
    static List<List<String>> rows(boolean defects) {
        var rows = new ArrayList<>(IntStream.rangeClosed(1, 20)
                .mapToObj(i -> List.of("C%03d".formatted(i), "cliente" + i + "@example.com", "24")).toList());
        rows.set(8, List.of("C009", "cliente9@example.com", "45.0"));
        if (defects) {
            replace(rows, 4, 1, ""); replace(rows, 8, 1, "   ");
            replace(rows, 11, 0, "C003"); replace(rows, 14, 0, "");
            replace(rows, 6, 2, "17"); replace(rows, 17, 2, "treinta"); replace(rows, 19, 2, "");
        }
        return rows;
    }
    private static void replace(List<List<String>> rows, int row, int column, String value) {
        var changed = new ArrayList<>(rows.get(row - 1)); changed.set(column, value); rows.set(row - 1, changed);
    }
    static String csv(boolean defects) {
        return "id_cliente,correo,edad\n" + String.join("\n", rows(defects).stream().map(row -> String.join(",", row)).toList()) + "\n";
    }
}
