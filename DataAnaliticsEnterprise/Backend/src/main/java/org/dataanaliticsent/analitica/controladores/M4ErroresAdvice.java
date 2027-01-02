package org.dataanaliticsent.analitica.controladores;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.dataanaliticsent.TroncoComun.autorizacion.AccesoDenegadoException;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.dataanaliticsent.analitica.servicios.AssetNoEncontradoException;
import org.dataanaliticsent.analitica.servicios.LecturasApiNoDisponibleException;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import tools.jackson.core.JacksonException;

/**
 * Errores propios de M4 en application/problem+json. Solo aplica a los controladores de analítica;
 * identidad y acceso denegado siguen resolviéndose en el manejador del tronco común.
 */
@RestControllerAdvice(assignableTypes = M4AnaliticaController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class M4ErroresAdvice {

    private final ProblemasHttp problemas;

    public M4ErroresAdvice(ProblemasHttp problemas) {
        this.problemas = problemas;
    }

    @ExceptionHandler(AccesoDenegadoException.class)
    public void accesoDenegado(HttpServletRequest request, HttpServletResponse response,
            AccesoDenegadoException ex) throws IOException {
        problemas.escribir(request, response, 403, "ACCESS_DENIED", ex.getMessage());
    }

    @ExceptionHandler(AssetNoEncontradoException.class)
    public void activoNoEncontrado(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problemas.escribir(request, response, 404, "ASSET_NOT_FOUND",
                "El activo no existe o no pertenece al proyecto");
    }

    @ExceptionHandler(LecturasApiNoDisponibleException.class)
    public void lecturasNoDisponible(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problemas.escribir(request, response, 503, "ANALYTICS_UNAVAILABLE",
                "TC13/M1 no integrado en este perfil de arranque");
    }

    @ExceptionHandler(LecturasException.class)
    public void lecturaFallida(HttpServletRequest request, HttpServletResponse response,
            LecturasException ex) throws IOException {
        switch (ex.codigo()) {
            case SOURCE_DISABLED, BUSY, UNAVAILABLE, CAPTURE_UNAVAILABLE ->
                problemas.escribir(request, response, 503, "ANALYTICS_UNAVAILABLE",
                        "La fuente de datos o la lectura no están disponibles");
            case NOT_FOUND ->
                problemas.escribir(request, response, 404, "ASSET_NOT_FOUND",
                        "El activo o la versión de metadatos no existen");
            case INVALID, FORMAT, STALE_METADATA, TOO_LARGE ->
                problemas.escribir(request, response, 400, "INVALID_REQUEST",
                        "La solicitud de lectura es inválida o los metadatos están obsoletos");
            default ->
                problemas.escribir(request, response, 503, "ANALYTICS_UNAVAILABLE",
                        "No se pudo completar la operación de analítica");
        }
    }

    @ExceptionHandler({
        IllegalArgumentException.class,
        JacksonException.class,
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class
    })
    public void solicitudInvalida(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problemas.escribir(request, response, 400, "INVALID_REQUEST", "Revisa los campos de la solicitud de analítica");
    }

    @ExceptionHandler(DataAccessException.class)
    public void analiticaNoDisponible(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problemas.escribir(request, response, 503, "ANALYTICS_UNAVAILABLE",
                "No se pudo completar la operación de analítica");
    }
}
