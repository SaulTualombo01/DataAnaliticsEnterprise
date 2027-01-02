package org.dataanaliticsent.Catalogo.internal.dominio;

import java.util.List;

/** Campos en preorden: cada objeto o arreglo precede a sus campos anidados. */
public record EsquemaJson(List<Campo> campos, int sampledRecords, boolean sampleComplete) {
    public record Campo(String name, String path, String nativeType, CampoDatos.TipoLogico type, Boolean nullable) {}
    public EsquemaJson { campos = List.copyOf(campos); }
}
