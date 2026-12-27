package org.dataanaliticsent.TroncoComun.lecturas.internal.presentacion;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.io.IOException;
import jakarta.servlet.http.*;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasException;
import org.dataanaliticsent.TroncoComun.autorizacion.AccesoDenegadoException;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadNoVerificadaException;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.springframework.dao.DataAccessException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.*;

@Order(Ordered.HIGHEST_PRECEDENCE)
@ConditionalOnProperty(name="tic.reads.enabled", havingValue="true")
@RestControllerAdvice(assignableTypes={LecturasController.class,ConcesionesContenidoController.class})
public class ErroresLecturasHttp {
    private final ProblemasHttp salida;
    public ErroresLecturasHttp(ProblemasHttp salida){this.salida=salida;}
    @ExceptionHandler(LecturasException.class)public void negocio(LecturasException e,HttpServletRequest q,HttpServletResponse r)throws IOException {
        int status=switch(e.codigo()){case INVALID,UNSUPPORTED_CONNECTOR->422;case FORMAT->415;case TOO_LARGE->413;case NOT_FOUND->404;
            case SOURCE_DISABLED,STALE_METADATA,SOURCE_CHANGED,QUOTA,CONFLICT->409;default->503;};
        salida.escribir(q,r,status,"READ_"+e.codigo().name(),"No se pudo completar la operación de lectura; revisa su configuración y permisos");
    }
    @ExceptionHandler(AccesoDenegadoException.class)public void permiso(AccesoDenegadoException e,HttpServletRequest q,HttpServletResponse r)throws IOException {
        switch(e.motivo()){case SIN_IDENTIDAD,CUENTA_NO_ACTIVA->identidad(q,r);case CONTEXTO_NO_AUTORIZADO,RECURSO_NO_VALIDADO,ALCANCE_INSUFICIENTE->salida.escribir(q,r,404,"RESOURCE_NOT_FOUND","El recurso no está disponible");default->salida.escribir(q,r,403,"CONTENT_ACCESS_DENIED","La operación requiere una concesión de contenido vigente");}
    }
    @ExceptionHandler(IdentidadNoVerificadaException.class)public void identidad(HttpServletRequest q,HttpServletResponse r)throws IOException{salida.escribir(q,r,401,"AUTHENTICATION_REQUIRED","Inicia sesión para continuar");}
    @ExceptionHandler(DataAccessException.class)public void base(HttpServletRequest q,HttpServletResponse r)throws IOException{salida.escribir(q,r,503,"READ_UNAVAILABLE","No se pudo confirmar el recibo o la concesión; no se entrega contenido");}
    @ExceptionHandler(Exception.class)public void otro(HttpServletRequest q,HttpServletResponse r)throws IOException{salida.escribir(q,r,500,"INTERNAL_ERROR","No se pudo completar la operación de lectura");}
}
