package org.dataanaliticsent.Catalogo;
public class ConexionFuenteException extends RuntimeException {
    public enum Codigo { INVALID, FORMAT, TOO_LARGE, INSECURE_TRANSPORT, CONFLICT, SOURCE_DISABLED, CREDENTIALS_NOT_CONFIGURED, TARGET_NOT_ALLOWED, BUSY, AUTHENTICATION_FAILED, ORIGIN_UNAVAILABLE, TIMEOUT }
    private final Codigo codigo;
    public ConexionFuenteException(Codigo c){super("No se pudo completar la operación de conexión: "+c);codigo=c;}
    public Codigo codigo(){return codigo;}
}
