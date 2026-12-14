package org.dataanaliticsent.Catalogo.internal.presentacion;
import org.dataanaliticsent.Catalogo.*;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class TransporteCredencialesTests {
    @Test void httpSeRechazaSinOptInAunqueSeaLocal()throws Exception{
        var api=mock(ConexionFuentesApi.class);var controller=new ConexionFuentesController(api,mock(ProblemasHttp.class),false);
        var req=new MockHttpServletRequest();req.setRemoteAddr("127.0.0.1");
        var e=assertThrows(ConexionFuenteException.class,()->controller.guardar("p","s",req,new MockHttpServletResponse()));
        assertEquals(ConexionFuenteException.Codigo.INSECURE_TRANSPORT,e.codigo());verifyNoInteractions(api);
    }
    @Test void forwardedProtoNoAutorizaUnClienteRemoto()throws Exception{
        var api=mock(ConexionFuentesApi.class);var controller=new ConexionFuentesController(api,mock(ProblemasHttp.class),true);
        var req=new MockHttpServletRequest();req.setRemoteAddr("203.0.113.10");req.addHeader("X-Forwarded-Proto","https");
        var e=assertThrows(ConexionFuenteException.class,()->controller.guardar("p","s",req,new MockHttpServletResponse()));
        assertEquals(ConexionFuenteException.Codigo.INSECURE_TRANSPORT,e.codigo());verifyNoInteractions(api);
    }
    @Test void httpsPasaLaBarreraDeTransportePeroExigeJsonValido()throws Exception{
        var api=mock(ConexionFuentesApi.class);var controller=new ConexionFuentesController(api,mock(ProblemasHttp.class),false);
        var req=new MockHttpServletRequest();req.setSecure(true);req.setContentType("application/json");req.setContent("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var e=assertThrows(ConexionFuenteException.class,()->controller.guardar("p","s",req,new MockHttpServletResponse()));
        assertEquals(ConexionFuenteException.Codigo.INVALID,e.codigo());verifyNoInteractions(api);
    }
}
