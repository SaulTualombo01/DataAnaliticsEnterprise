package org.dataanaliticsent.Catalogo;

/** No conserva valores de celdas, nombres de archivos ni causas del parser. */
public class CsvException extends RuntimeException {
    public enum Codigo { INVALID, TOO_LARGE, SAMPLE_LIMIT, FORMAT, NOT_FOUND, SOURCE_STATE,
        REVISION, QUOTA, BUSY, STORAGE_UNAVAILABLE, INTEGRITY, STRUCTURE_CONFLICT }
    private final Codigo codigo;
    public CsvException(Codigo codigo) { super("CSV: " + codigo); this.codigo=codigo; }
    public Codigo codigo() { return codigo; }
}
