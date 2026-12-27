package org.dataanaliticsent.TroncoComun.lecturas;

public class LecturasException extends RuntimeException {
    public enum Codigo { INVALID, FORMAT, TOO_LARGE, NOT_FOUND, SOURCE_DISABLED, STALE_METADATA,
        SOURCE_CHANGED, UNSUPPORTED_CONNECTOR, CAPTURE_UNAVAILABLE, BUSY, QUOTA, CONFLICT, UNAVAILABLE }
    private final Codigo codigo;
    public LecturasException(Codigo codigo){super("Lectura rechazada: "+codigo);this.codigo=codigo;}
    public Codigo codigo(){return codigo;}
}
