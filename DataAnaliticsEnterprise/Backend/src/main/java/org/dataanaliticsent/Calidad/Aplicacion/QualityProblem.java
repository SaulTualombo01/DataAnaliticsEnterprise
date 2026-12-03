package org.dataanaliticsent.Calidad.Aplicacion;

public class QualityProblem extends RuntimeException {
    private final int status;
    private final String code;
    public QualityProblem(int status, String code, String message) {
        super(message); this.status = status; this.code = code;
    }
    public int status() { return status; }
    public String code() { return code; }
    public static QualityProblem missing() { return new QualityProblem(404, "NOT_FOUND", "El recurso no está disponible en este proyecto."); }
    public static QualityProblem conflict() { return new QualityProblem(412, "REVISION_CHANGED", "La versión cambió. Actualiza antes de continuar."); }
}
