package org.dataanaliticsent.Catalogo;

/** No conserva valores, claves del documento ni causas del parser. */
public class JsonException extends RuntimeException {
    public enum Codigo { INVALID, TOO_LARGE, FORMAT, LIMIT_EXCEEDED, POINTER_NOT_FOUND, RECORDS_UNSUPPORTED, EMPTY,
        NOT_FOUND, SOURCE_STATE, REVISION, QUOTA, BUSY, STORAGE_UNAVAILABLE, INTEGRITY, STRUCTURE_CONFLICT }
    private final Codigo codigo;
    public JsonException(Codigo codigo) { super("JSON: " + codigo); this.codigo = codigo; }
    public Codigo codigo() { return codigo; }
}
