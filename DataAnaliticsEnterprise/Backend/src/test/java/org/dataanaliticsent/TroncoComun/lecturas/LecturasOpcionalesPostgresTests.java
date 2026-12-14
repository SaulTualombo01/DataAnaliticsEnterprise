package org.dataanaliticsent.TroncoComun.lecturas;

import java.util.UUID;
import javax.sql.DataSource;
import org.dataanaliticsent.TroncoComun.autorizacion.internal.dominio.RepositorioPermisos;
import org.dataanaliticsent.TroncoComun.contexto.internal.dominio.RepositorioParticipacion;
import org.dataanaliticsent.TroncoComun.migraciones.internal.infraestructura.ConfiguracionMigraciones;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import static org.junit.jupiter.api.Assertions.*;

/** Mismo contrato de integración en el artefacto TC aislado y en el artefacto con catálogo. */
@Tag("postgres")
@SpringBootTest
class LecturasOpcionalesPostgresTests {
    @Autowired ApplicationContext contexto;
    @Autowired JdbcClient jdbc;
    @Autowired DataSource dataSource;
    @Autowired RepositorioPermisos permisos;
    @Autowired RepositorioParticipacion participacion;
    private boolean integrado(){return getClass().getClassLoader().getResource("db/migration/V64__catalogo_m1.sql")!=null;}

    @Test void componenteYEndpointsCoincidenConElPerfilSinConsultarTablasAusentes(){
        boolean activo=integrado();
        assertEquals(activo,!contexto.getBeansOfType(LecturasApi.class).isEmpty());
        assertEquals(activo,!contexto.getBeansOfType(ConcesionesContenidoApi.class).isEmpty());
        var mapping=contexto.getBean("requestMappingHandlerMapping",RequestMappingHandlerMapping.class);
        assertEquals(activo,mapping.getHandlerMethods().keySet().stream().anyMatch(r->r.getPatternValues().stream().anyMatch(p->p.endsWith("/reads"))));
        // lectura.* llega con V9 en ambos perfiles; el esquema lecturas de M0/M1 ya no existe.
        assertTrue(jdbc.sql("SELECT to_regclass('lectura.recibo') IS NOT NULL").query(Boolean.class).single());
        assertFalse(jdbc.sql("SELECT to_regclass('lecturas.recibo') IS NOT NULL").query(Boolean.class).single());
        assertEquals(activo,jdbc.sql("SELECT to_regclass('autorizacion.concesion_contenido') IS NOT NULL").query(Boolean.class).single());
        assertTrue(participacion.permisosProyecto(UUID.randomUUID(),UUID.randomUUID()).isEmpty());
        assertTrue(permisos.alcances(UUID.randomUUID(),"tc13.content.read",UUID.randomUUID()).isEmpty());
        assertEquals(activo?83L:78L,jdbc.sql("SELECT count(*) FROM autorizacion.permiso WHERE code NOT LIKE 'm3.%' AND code NOT LIKE 'm2.%'").query(Long.class).single());
    }

    @Test void opcionIncompatibleFallaSinModificarElHistorial(){
        String before=jdbc.sql("SELECT jsonb_agg(to_jsonb(h) ORDER BY installed_rank)::text FROM flyway_schema_history h").query(String.class).single();
        var conf=Flyway.configure().dataSource(dataSource);
        // Con V64–V67 en la línea común, desactivar lecturas ya no cambia las migraciones; activarlas sin catálogo falla.
        if(integrado())assertDoesNotThrow(()->ConfiguracionMigraciones.preparar(conf,false));
        else assertThrows(IllegalStateException.class,()->ConfiguracionMigraciones.preparar(conf,true));
        assertEquals(before,jdbc.sql("SELECT jsonb_agg(to_jsonb(h) ORDER BY installed_rank)::text FROM flyway_schema_history h").query(String.class).single());
    }
}
