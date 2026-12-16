package org.dataanaliticsent.Catalogo.internal.presentacion;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import org.dataanaliticsent.Catalogo.*;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DescubrimientoHttpTests {
    private final UUID project=UUID.randomUUID(),source=UUID.randomUUID();
    private MockHttpServletRequest req(String body){var r=new MockHttpServletRequest();r.setContentType("application/json");r.setContent(body.getBytes(StandardCharsets.UTF_8));return r;}
    @Test void jsonExactoPropagaRevisionYDevuelveSoloMetadatos()throws Exception {
        var api=mock(DescubrimientoPostgresApi.class);var request=new DescubrimientoPostgresApi.Solicitud(project,source,List.of("public"),3L);
        when(api.descubrir(request)).thenReturn(new DescubrimientoPostgresApi.Resultado(UUID.randomUUID(),project,source,Instant.now(),List.of()));
        var out=new MockHttpServletResponse();new DescubrimientoMetadatosController(api,mock(DescubrimientoMysqlApi.class),new ProblemasHttp(new ObjectMapper())).descubrir(project.toString(),source.toString(),req("{\"expected_revision\":3,\"schemas\":[\"public\"]}"),out);
        assertEquals(201,out.getStatus());assertTrue(out.getContentAsString().contains("\"tables\":[]"));assertEquals("no-store",out.getHeader("Cache-Control"));verify(api).descubrir(request);
    }
    @Test void parametrosDuplicadosSqlActorCoercionesYContenidoAdicionalNoLleganAlServicio() {
        var api=mock(DescubrimientoPostgresApi.class);var controller=new DescubrimientoMetadatosController(api,mock(DescubrimientoMysqlApi.class),new ProblemasHttp(new ObjectMapper()));
        for(String body:List.of("{}","{\"expected_revision\":1,\"schemas\":[\"public\"],\"sql\":\"SELECT *\"}","{\"expected_revision\":\"1\",\"schemas\":[\"public\"]}","{\"expected_revision\":1,\"schemas\":[1]}","{\"expected_revision\":1,\"expected_revision\":2,\"schemas\":[\"public\"]}","{\"expected_revision\":1,\"schemas\":[\"public\"]} {}"))
            assertThrows(IllegalArgumentException.class,()->controller.descubrir(project.toString(),source.toString(),req(body),new MockHttpServletResponse()));
        verifyNoInteractions(api);
    }
    @Test void limitaTamanoYTipoAntesDeInvocarOrigen() {
        var api=mock(DescubrimientoPostgresApi.class);var controller=new DescubrimientoMetadatosController(api,mock(DescubrimientoMysqlApi.class),new ProblemasHttp(new ObjectMapper()));
        var request=req("x".repeat(16385));assertThrows(FuentesException.class,()->controller.descubrir(project.toString(),source.toString(),request,new MockHttpServletResponse()));
        request.setContentType("text/plain");assertThrows(FuentesException.class,()->controller.descubrir(project.toString(),source.toString(),request,new MockHttpServletResponse()));verifyNoInteractions(api);
    }
    @Test void mysqlSoloAceptaRevisionYNoRecibeEsquemas()throws Exception {
        var mysql=mock(DescubrimientoMysqlApi.class);var controller=new DescubrimientoMetadatosController(mock(DescubrimientoPostgresApi.class),mysql,new ProblemasHttp(new ObjectMapper()));
        var request=new DescubrimientoMysqlApi.Solicitud(project,source,4);
        when(mysql.descubrirMysql(request)).thenReturn(new DescubrimientoPostgresApi.Resultado(UUID.randomUUID(),project,source,Instant.now(),List.of()));
        var out=new MockHttpServletResponse();controller.descubrirMysql(project.toString(),source.toString(),req("{\"expected_revision\":4}"),out);
        assertEquals(201,out.getStatus());verify(mysql).descubrirMysql(request);
        for(String body:List.of("{}","{\"expected_revision\":4,\"schemas\":[\"ventas\"]}","{\"expected_revision\":-1}","{\"expected_revision\":\"4\"}"))
            assertThrows(IllegalArgumentException.class,()->controller.descubrirMysql(project.toString(),source.toString(),req(body),new MockHttpServletResponse()));
        verifyNoMoreInteractions(mysql);
    }
}
