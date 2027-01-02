package org.dataanaliticsent.Calidad.Presentacion;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.dataanaliticsent.Calidad.Aplicacion.QualityProblem;
import org.dataanaliticsent.Calidad.Dominio.CsvParser;
import org.dataanaliticsent.Calidad.Infraestructura.CsvCipher;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasException;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.http.converter.HttpMessageNotReadableException;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackageClasses = QualityController.class)
public class QualityErrors {
    private final ProblemasHttp problems;
    public QualityErrors(ProblemasHttp problems) { this.problems = problems; }
    @ExceptionHandler(LecturasException.class)
    public void reading(LecturasException failure, HttpServletRequest request, HttpServletResponse response) throws IOException {
        int status = switch (failure.codigo()) {
            case INVALID, UNSUPPORTED_CONNECTOR -> 422;
            case FORMAT -> 415;
            case TOO_LARGE -> 413;
            case NOT_FOUND -> 404;
            case SOURCE_DISABLED, STALE_METADATA, SOURCE_CHANGED, QUOTA, CONFLICT -> 409;
            default -> 503;
        };
        problems.escribir(request, response, status, "READ_" + failure.codigo(), "No se pudo completar la lectura TC13. Revisa su configuración y permisos.");
    }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public void json(HttpMessageNotReadableException failure, HttpServletRequest request, HttpServletResponse response) throws IOException {
        Throwable cause = failure;
        for (int level = 0; level < 20 && cause != null; level++, cause = cause.getCause()) {
            if (cause instanceof QualityAccessFilter.BodyLimitException) {
                problems.escribir(request, response, 413, "QUALITY_BODY_LIMIT", "Los parámetros de Calidad admiten hasta 256 KB."); return;
            }
        }
        problems.escribir(request, response, 400, "QUALITY_INVALID_JSON", "Revisa el JSON de la solicitud.");
    }
    @ExceptionHandler(QualityProblem.class)
    public void problem(QualityProblem failure, HttpServletRequest request, HttpServletResponse response) throws IOException {
        problems.escribir(request, response, failure.status(), failure.code(), failure.getMessage());
    }
    @ExceptionHandler(CsvCipher.Unavailable.class)
    public void key(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problems.escribir(request, response, 503, "CSV_KEY_UNAVAILABLE", "El administrador debe configurar la clave de cifrado de CSV.");
    }
    @ExceptionHandler({MaxUploadSizeExceededException.class, CsvParser.LimitException.class})
    public void limit(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problems.escribir(request, response, 413, "CSV_LIMIT", "El CSV admite hasta 10 MB y 10.000 filas.");
    }
    @ExceptionHandler(IllegalArgumentException.class)
    public void invalid(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problems.escribir(request, response, 422, "QUALITY_INVALID_REQUEST", "Revisa el formato CSV, los campos y los parámetros de las reglas.");
    }
}
