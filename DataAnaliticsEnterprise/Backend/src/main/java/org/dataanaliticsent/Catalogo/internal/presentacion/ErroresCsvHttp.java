package org.dataanaliticsent.Catalogo.internal.presentacion;

import java.io.IOException;
import jakarta.servlet.http.*;
import org.dataanaliticsent.Catalogo.CsvException;
import org.dataanaliticsent.TroncoComun.autorizacion.AccesoDenegadoException;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadNoVerificadaException;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.annotation.*;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes=CsvController.class)
public class ErroresCsvHttp {
    private final ProblemasHttp salida;
    public ErroresCsvHttp(ProblemasHttp salida){this.salida=salida;}
    @ExceptionHandler(CsvException.class)public void csv(CsvException e,HttpServletRequest req,HttpServletResponse res)throws IOException {
        int status=switch(e.codigo()){
            case INVALID,SAMPLE_LIMIT->422;case TOO_LARGE->413;case FORMAT->415;case NOT_FOUND->404;
            case SOURCE_STATE,REVISION,QUOTA,STRUCTURE_CONFLICT->409;case BUSY,STORAGE_UNAVAILABLE,INTEGRITY->503;
        };
        salida.escribir(req,res,status,"CSV_"+e.codigo().name(),"No se pudo completar la operación CSV; revisa su configuración y límites");
    }
    @ExceptionHandler(AccesoDenegadoException.class)public void permiso(AccesoDenegadoException e,HttpServletRequest req,HttpServletResponse res)throws IOException {
        switch(e.motivo()){
            case SIN_IDENTIDAD,CUENTA_NO_ACTIVA->identidad(req,res);
            case CONTEXTO_NO_AUTORIZADO,RECURSO_NO_VALIDADO,ALCANCE_INSUFICIENTE->salida.escribir(req,res,404,"RESOURCE_NOT_FOUND","El recurso no está disponible");
            default->salida.escribir(req,res,403,"ACCESS_DENIED","La operación no está autorizada");
        }
    }
    @ExceptionHandler(IdentidadNoVerificadaException.class)public void identidad(HttpServletRequest req,HttpServletResponse res)throws IOException {salida.escribir(req,res,401,"AUTHENTICATION_REQUIRED","Inicia sesión para continuar");}
    @ExceptionHandler(ParametrosCatalogo.Invalida.class)public void parametros(ParametrosCatalogo.Invalida e,HttpServletRequest req,HttpServletResponse res)throws IOException {salida.escribir(req,res,422,"VALIDATION_ERROR","Revisa los parámetros indicados",e.errors());}
    @ExceptionHandler(DataAccessException.class)public void base(HttpServletRequest req,HttpServletResponse res)throws IOException {salida.escribir(req,res,503,"CSV_UNAVAILABLE","No se pudo completar la operación CSV");}
    @ExceptionHandler(Exception.class)public void interno(HttpServletRequest req,HttpServletResponse res)throws IOException {salida.escribir(req,res,500,"INTERNAL_ERROR","No se pudo completar la operación CSV");}
}
