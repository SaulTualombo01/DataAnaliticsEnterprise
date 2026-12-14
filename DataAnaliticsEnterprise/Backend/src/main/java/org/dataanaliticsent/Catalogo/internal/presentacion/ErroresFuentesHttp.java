package org.dataanaliticsent.Catalogo.internal.presentacion;

import java.io.IOException;
import jakarta.servlet.http.*;
import org.dataanaliticsent.Catalogo.FuentesException;
import org.dataanaliticsent.TroncoComun.autorizacion.AccesoDenegadoException;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadNoVerificadaException;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.*;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes=FuentesController.class)
public class ErroresFuentesHttp {
    private final ProblemasHttp salida;
    public ErroresFuentesHttp(ProblemasHttp salida){this.salida=salida;}
    @ExceptionHandler(FuentesException.class) public void negocio(FuentesException e,HttpServletRequest req,HttpServletResponse res)throws IOException{
        switch(e.tipo()){
            case FORMATO->salida.escribir(req,res,415,"UNSUPPORTED_MEDIA_TYPE","Utiliza application/json");
            case DEMASIADO_GRANDE->salida.escribir(req,res,413,"REQUEST_TOO_LARGE","La solicitud supera el tamaño admitido");
            case INVALIDA->salida.escribir(req,res,422,"VALIDATION_ERROR","Revisa los parámetros de la fuente");
            case NO_DISPONIBLE->noDisponible(req,res);
            case REVISION->salida.escribir(req,res,409,"SOURCE_REVISION_CONFLICT","Actualiza la fuente antes de guardar los cambios");
            case ESTADO->salida.escribir(req,res,409,"SOURCE_STATE_CONFLICT","La fuente retirada conserva su historial y no admite cambios");
            case DESTINO_PROTEGIDO->salida.escribir(req,res,409,"SOURCE_DESTINATION_LOCKED","El destino requiere una fuente deshabilitada, sin activos ni credenciales vinculadas");
        }
    }
    private void noDisponible(HttpServletRequest req,HttpServletResponse res)throws IOException{salida.escribir(req,res,404,"RESOURCE_NOT_FOUND","La fuente no está disponible para esta operación");}
    @ExceptionHandler(AccesoDenegadoException.class) public void permiso(AccesoDenegadoException e,HttpServletRequest req,HttpServletResponse res)throws IOException{
        switch(e.motivo()){
            case SIN_IDENTIDAD,CUENTA_NO_ACTIVA->identidad(req,res);
            case CONTEXTO_NO_AUTORIZADO,RECURSO_NO_VALIDADO,ALCANCE_INSUFICIENTE->noDisponible(req,res);
            default->salida.escribir(req,res,403,"ACCESS_DENIED","La operación no está autorizada");
        }
    }
    @ExceptionHandler(IdentidadNoVerificadaException.class) public void identidad(HttpServletRequest req,HttpServletResponse res)throws IOException{salida.escribir(req,res,401,"AUTHENTICATION_REQUIRED","Inicia sesión para continuar");}
    @ExceptionHandler(ParametrosCatalogo.Invalida.class) public void parametros(ParametrosCatalogo.Invalida e,HttpServletRequest req,HttpServletResponse res)throws IOException{salida.escribir(req,res,422,"VALIDATION_ERROR","Revisa los parámetros indicados",e.errors());}
    @ExceptionHandler(HttpMessageNotReadableException.class) public void json(HttpServletRequest req,HttpServletResponse res)throws IOException{salida.escribir(req,res,422,"VALIDATION_ERROR","Envía un objeto JSON con los campos admitidos");}
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class) public void formato(HttpServletRequest req,HttpServletResponse res)throws IOException{salida.escribir(req,res,415,"UNSUPPORTED_MEDIA_TYPE","Utiliza application/json");}
    @ExceptionHandler(DataAccessException.class) public void base(HttpServletRequest req,HttpServletResponse res)throws IOException{salida.escribir(req,res,503,"SOURCES_UNAVAILABLE","No se pudo completar la operación de fuentes");}
    @ExceptionHandler(Exception.class) public void interno(HttpServletRequest req,HttpServletResponse res)throws IOException{salida.escribir(req,res,500,"INTERNAL_ERROR","No se pudo completar la operación de fuentes");}
}
