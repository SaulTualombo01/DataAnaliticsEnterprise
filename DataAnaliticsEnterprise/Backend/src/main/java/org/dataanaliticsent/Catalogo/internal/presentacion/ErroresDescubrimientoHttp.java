package org.dataanaliticsent.Catalogo.internal.presentacion;

import java.io.IOException;
import java.util.NoSuchElementException;
import jakarta.servlet.http.*;
import org.dataanaliticsent.Catalogo.*;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.bind.annotation.*;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes=DescubrimientoMetadatosController.class)
public class ErroresDescubrimientoHttp extends ErroresConexionFuentesHttp {
    private final ProblemasHttp salida;
    public ErroresDescubrimientoHttp(ProblemasHttp salida){super(salida);this.salida=salida;}
    @ExceptionHandler(DescubrimientoFallidoException.class)public void origen(DescubrimientoFallidoException e,HttpServletRequest q,HttpServletResponse r)throws IOException {
        salida.escribir(q,r, e.codigo()==DescubrimientoFallidoException.Codigo.LIMITE_EXCEDIDO?422:503,"DISCOVERY_"+e.codigo().name(),"No se pudo completar el descubrimiento; revisa el acceso y los límites del origen");
    }
    @ExceptionHandler(FuentesException.class)public void fuente(FuentesException e,HttpServletRequest q,HttpServletResponse r)throws IOException {
        int status=switch(e.tipo()){case FORMATO->415;case DEMASIADO_GRANDE->413;case REVISION->409;default->422;};
        salida.escribir(q,r,status,"DISCOVERY_REQUEST_REJECTED","Revisa la solicitud y la revisión de la fuente");
    }
    @ExceptionHandler(IllegalArgumentException.class)public void invalida(HttpServletRequest q,HttpServletResponse r)throws IOException{salida.escribir(q,r,422,"VALIDATION_ERROR","Revisa los esquemas y el estado de la fuente");}
    @ExceptionHandler(NoSuchElementException.class)public void ausente(HttpServletRequest q,HttpServletResponse r)throws IOException{salida.escribir(q,r,404,"RESOURCE_NOT_FOUND","La fuente no está disponible");}
    @ExceptionHandler({ConflictoCatalogoException.class,IllegalStateException.class})public void conflicto(HttpServletRequest q,HttpServletResponse r)throws IOException{salida.escribir(q,r,409,"CATALOG_CONFLICT","Actualiza la fuente y revisa si el alcance ya fue catalogado");}
}
