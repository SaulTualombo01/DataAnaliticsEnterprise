package org.dataanaliticsent.Catalogo;

public class FuentesException extends RuntimeException {
    public enum Tipo { INVALIDA, DEMASIADO_GRANDE, FORMATO, NO_DISPONIBLE, REVISION, ESTADO, DESTINO_PROTEGIDO }
    private final Tipo tipo;
    public FuentesException(Tipo tipo){super("No se pudo completar la operación de fuente");this.tipo=tipo;}
    public Tipo tipo(){return tipo;}
}
