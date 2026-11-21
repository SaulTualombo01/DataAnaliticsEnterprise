package org.dataanaliticsent.Catalogo.internal.dominio;

import java.util.List;

public record EsquemaCsv(List<Columna> columnas, int sampledRows, boolean sampleComplete) {
    public record Columna(String name, CampoDatos.TipoLogico type, Boolean nullable) {}
    public EsquemaCsv { columnas=List.copyOf(columnas); }
}
