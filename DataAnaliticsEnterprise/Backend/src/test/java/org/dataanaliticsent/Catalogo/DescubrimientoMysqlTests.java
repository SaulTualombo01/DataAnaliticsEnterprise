package org.dataanaliticsent.Catalogo;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.dataanaliticsent.Catalogo.CatalogoApi.*;
import org.dataanaliticsent.Catalogo.DescubrimientoFallidoException.Codigo;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.dataanaliticsent.TroncoComun.secretos.CredencialConexion;
import org.dataanaliticsent.TroncoComun.secretos.SecretosApi;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/** M1-09 contra un MySQL temporal real que preparan tools/verificar_postgres.py y Verificar-Calidad.ps1. */
@Tag("postgres")
@SpringBootTest
@Execution(ExecutionMode.SAME_THREAD)
class DescubrimientoMysqlTests {
    @Autowired DescubrimientoMysqlApi discovery;
    @Autowired ConexionFuentesApi conexion;
    @Autowired CatalogoApi catalogo;
    @Autowired SecretosApi secretos;
    @Autowired JdbcClient jdbc;
    @MockitoBean IdentidadActualApi identidad;

    @Test void descubreSoloLasTablasConcedidasConTiposClavesYProcedenciaSinLeerFilas() {
        var f = fixture(env("TIC_MYSQL_PASSWORD"));
        var r = descubrir(f);
        assertEquals(List.of("clientes", "externos", "lineas", "pedidos"), r.tables().stream().map(DescubrimientoPostgresApi.TablaRegistrada::name).sorted().toList());
        assertTrue(r.tables().stream().allMatch(t -> t.namespace().equals("ventas_m109")));

        var clientes = tabla(r, "clientes");
        var campos = catalogo.listarCampos(f.project(), clientes.assetId());
        assertEquals(List.of("id", "email", "activo", "creado", "saldo", "perfil"), campos.stream().map(CampoCatalogo::name).toList());
        assertEquals(List.of(TipoLogico.INTEGER, TipoLogico.STRING, TipoLogico.BOOLEAN, TipoLogico.DATETIME, TipoLogico.NUMBER, TipoLogico.UNKNOWN),
                campos.stream().map(CampoCatalogo::logicalType).toList());
        assertEquals("varchar(120)", campos.get(1).nativeType());
        assertFalse(campos.get(1).nullable()); assertTrue(campos.get(4).nullable());
        var claves = catalogo.listarRestricciones(f.project(), clientes.assetId());
        assertTrue(claves.stream().anyMatch(k -> k.kind() == TipoRestriccion.PK));
        assertTrue(claves.stream().anyMatch(k -> k.kind() == TipoRestriccion.UNIQUE && k.name().equals("clientes_email_uniq")));

        var lineas = tabla(r, "lineas");
        var pk = catalogo.listarRestricciones(f.project(), lineas.assetId()).stream().filter(k -> k.kind() == TipoRestriccion.PK).findFirst().orElseThrow();
        assertEquals(2, pk.members().size());
        var fk = catalogo.listarRestricciones(f.project(), tabla(r, "pedidos").assetId()).stream()
                .filter(k -> k.name().equals("pedidos_cliente_fk")).findFirst().orElseThrow();
        assertEquals(clientes.assetId(), fk.targetAssetId());
        assertEquals(ResolucionReferencia.RESOLVED, fk.resolution());
        var externa = catalogo.listarRestricciones(f.project(), tabla(r, "externos").assetId()).stream()
                .filter(k -> k.name().equals("externos_secreta_fk")).findFirst().orElseThrow();
        assertNull(externa.targetAssetId());
        assertEquals(ResolucionReferencia.NOT_ACCESSIBLE, externa.resolution());
        assertNull(externa.members().getFirst().targetFieldName());

        var detalle = catalogo.consultarActivo(f.project(), clientes.assetId()).orElseThrow();
        assertEquals(OrigenEstructura.DECLARED, detalle.structureOrigin());
        assertEquals("ventas_m109", detalle.originNamespace());
        String guardado = jdbc.sql("SELECT string_agg(state_payload::text,'') FROM versionado.version_recurso WHERE project_id=:p")
                .param("p", f.project()).query(String.class).single();
        for (String sensible : List.of("valor-sensible-m109", "producto-sensible-m109", "nota-oculta", "oculta", env("TIC_MYSQL_PASSWORD"))) {
            assertFalse(guardado.contains(sensible), sensible);
        }
    }

    @Test void pruebaDeConexionYCredencialErroneaNoExponenDetalles() {
        var ok = fixture(env("TIC_MYSQL_PASSWORD"));
        assertEquals(ConexionFuentesApi.Codigo.SUCCESS, conexion.probar(ok.project(), ok.source(), revision(ok)).code());
        var bad = fixture("clave-incorrecta-" + UUID.randomUUID());
        assertEquals(ConexionFuentesApi.Codigo.AUTHENTICATION_FAILED, conexion.probar(bad.project(), bad.source(), revision(bad)).code());
        var e = assertThrows(DescubrimientoFallidoException.class, () -> descubrir(bad));
        assertEquals(Codigo.ORIGEN_NO_DISPONIBLE, e.codigo());
        assertFalse(e.getMessage().contains(env("TIC_MYSQL_USER")));
        assertEquals(0, activos(bad));
    }

    @Test void revisionDesfasadaYFuenteDeOtroMotorSeRechazanSinConectar() {
        var f = fixture(env("TIC_MYSQL_PASSWORD"));
        assertThrows(FuentesException.class, () -> discovery.descubrirMysql(new DescubrimientoMysqlApi.Solicitud(f.project(), f.source(), revision(f) + 1)));
        jdbc.sql("UPDATE catalogo.fuente SET type='postgresql' WHERE id=:id").param("id", f.source()).update();
        assertThrows(IllegalArgumentException.class, () -> descubrir(f));
        assertEquals(0, activos(f));
    }

    private DescubrimientoPostgresApi.Resultado descubrir(Fixture f) {
        return discovery.descubrirMysql(new DescubrimientoMysqlApi.Solicitud(f.project(), f.source(), revision(f)));
    }
    private long revision(Fixture f) {
        return jdbc.sql("SELECT revision FROM catalogo.fuente WHERE id=:id").param("id", f.source()).query(Long.class).single();
    }
    private static DescubrimientoPostgresApi.TablaRegistrada tabla(DescubrimientoPostgresApi.Resultado r, String name) {
        return r.tables().stream().filter(t -> t.name().equals(name)).findFirst().orElseThrow();
    }
    private long activos(Fixture f) {
        return jdbc.sql("SELECT count(*) FROM catalogo.activo WHERE project_id=:id").param("id", f.project()).query(Long.class).single();
    }
    private static String env(String key) {
        String value = System.getenv(key);
        assertNotNull(value, "Ejecutar con tools/verificar_postgres.py para preparar el MySQL temporal de M1-09");
        return value;
    }

    private Fixture fixture(String password) {
        UUID user = UUID.randomUUID(), org = UUID.randomUUID(), project = UUID.randomUUID(), om = UUID.randomUUID();
        UUID pm = UUID.randomUUID(), assignment = UUID.randomUUID(), source = UUID.randomUUID();
        jdbc.sql("INSERT INTO identidad.usuario(id,email,display_name) VALUES(:id,:email,'MySQL M1-09')").param("id", user).param("email", user + "@example.test").update();
        jdbc.sql("INSERT INTO contexto.organizacion(id,name) VALUES(:id,'MySQL M1-09')").param("id", org).update();
        jdbc.sql("INSERT INTO contexto.proyecto(id,organization_id,name) VALUES(:id,:org,'MySQL M1-09')").param("id", project).param("org", org).update();
        jdbc.sql("INSERT INTO contexto.membresia_organizacion(id,user_id,organization_id,assigned_by) VALUES(:id,:user,:org,:user)")
                .param("id", om).param("user", user).param("org", org).update();
        jdbc.sql("INSERT INTO contexto.membresia_proyecto(id,organization_membership_id,user_id,organization_id,project_id,assigned_by) VALUES(:id,:om,:user,:org,:project,:user)")
                .param("id", pm).param("om", om).param("user", user).param("org", org).param("project", project).update();
        jdbc.sql("INSERT INTO autorizacion.asignacion_rol(id,user_id,role_id,scope_type,project_membership_id,project_id,assigned_by) SELECT :id,:user,id,'PROJECT',:member,:project,:user FROM autorizacion.rol WHERE code='GESTOR_CATALOGO'")
                .param("id", assignment).param("user", user).param("member", pm).param("project", project).update();
        jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id,role_assignment_id,project_id,resource_scope) VALUES(:id,:assignment,:project,'PROJECT')")
                .param("id", UUID.randomUUID()).param("assignment", assignment).param("project", project).update();
        jdbc.sql("""
                INSERT INTO catalogo.fuente(id,project_id,name,type,status,connection_configuration,created_by,created_at,updated_at)
                VALUES(:id,:project,'Origen MySQL M1-09','mysql','enabled',
                    jsonb_build_object('host',CAST(:host AS text),'port',CAST(:port AS text),'database',CAST(:database AS text),'sslmode','disable'),:actor,now(),now())
                """).param("id", source).param("project", project).param("host", env("TIC_MYSQL_HOST"))
                .param("port", env("TIC_MYSQL_PORT")).param("database", env("TIC_MYSQL_DATABASE")).param("actor", user).update();
        when(identidad.usuarioId()).thenReturn(user);
        var destino = new SecretosApi.DestinoConexion(env("TIC_MYSQL_HOST"), Integer.parseInt(env("TIC_MYSQL_PORT")), env("TIC_MYSQL_DATABASE"), "disable");
        char[] u = env("TIC_MYSQL_USER").toCharArray(), p = password.toCharArray();
        try (var material = new CredencialConexion(u, p)) {
            var ref = secretos.registrar(project, source, destino, material, "Origen MySQL sintético");
            jdbc.sql("UPDATE catalogo.fuente SET credential_ref=:ref WHERE id=:id").param("ref", ref.id().toString()).param("id", source).update();
        } finally { Arrays.fill(u, '\0'); Arrays.fill(p, '\0'); }
        return new Fixture(user, project, source);
    }
    private record Fixture(UUID user, UUID project, UUID source) { }
}
