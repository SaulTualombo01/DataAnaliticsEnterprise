package org.dataanaliticsent.Catalogo.internal.presentacion;
import java.io.IOException;
import jakarta.servlet.http.*;
import org.dataanaliticsent.Catalogo.ConexionFuenteException;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.dataanaliticsent.TroncoComun.autorizacion.AccesoDenegadoException;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadNoVerificadaException;
import org.dataanaliticsent.TroncoComun.secretos.SecretosException;
import org.springframework.core.*;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.annotation.*;
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes=ConexionFuentesController.class)
public class ErroresConexionFuentesHttp {
    private final ProblemasHttp salida;
    public ErroresConexionFuentesHttp(ProblemasHttp salida){this.salida=salida;}
    private void write(HttpServletRequest q,HttpServletResponse r,int status,String code)throws IOException{salida.escribir(q,r,status,code,"No se pudo completar la operación de conexión");}
    @ExceptionHandler(ConexionFuenteException.class)public void conexion(ConexionFuenteException e,HttpServletRequest q,HttpServletResponse r)throws IOException{
        int status=switch(e.codigo()){
            case INVALID,TARGET_NOT_ALLOWED->422;case FORMAT->415;case TOO_LARGE->413;case INSECURE_TRANSPORT->403;
            case BUSY,AUTHENTICATION_FAILED,ORIGIN_UNAVAILABLE,TIMEOUT->503;default->409;
        };write(q,r,status,e.codigo().name());
    }
    @ExceptionHandler(SecretosException.class)public void secretos(SecretosException e,HttpServletRequest q,HttpServletResponse r)throws IOException{
        switch(e.codigo()){
            case INVALIDO->write(q,r,422,"VALIDATION_ERROR");case CONFLICTO->write(q,r,409,"CREDENTIAL_REVISION_CONFLICT");
            case NO_DISPONIBLE->write(q,r,409,"CREDENTIALS_UNAVAILABLE");
            default->write(q,r,503,"CREDENTIAL_SERVICE_UNAVAILABLE");
        }
    }
    @ExceptionHandler(AccesoDenegadoException.class)public void permisos(AccesoDenegadoException e,HttpServletRequest q,HttpServletResponse r)throws IOException{
        switch(e.motivo()){
            case SIN_IDENTIDAD,CUENTA_NO_ACTIVA->write(q,r,401,"AUTHENTICATION_REQUIRED");
            case CONTEXTO_NO_AUTORIZADO,RECURSO_NO_VALIDADO,ALCANCE_INSUFICIENTE->write(q,r,404,"RESOURCE_NOT_FOUND");
            default->write(q,r,403,"ACCESS_DENIED");
        }
    }
    @ExceptionHandler(IdentidadNoVerificadaException.class)public void identidad(HttpServletRequest q,HttpServletResponse r)throws IOException{write(q,r,401,"AUTHENTICATION_REQUIRED");}
    @ExceptionHandler(ParametrosCatalogo.Invalida.class)public void parametros(HttpServletRequest q,HttpServletResponse r)throws IOException{write(q,r,422,"VALIDATION_ERROR");}
    @ExceptionHandler(DataAccessException.class)public void datos(HttpServletRequest q,HttpServletResponse r)throws IOException{write(q,r,503,"SOURCES_UNAVAILABLE");}
    @ExceptionHandler(Exception.class)public void interno(HttpServletRequest q,HttpServletResponse r)throws IOException{write(q,r,500,"INTERNAL_ERROR");}
}
