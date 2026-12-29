package org.dataanaliticsent.TroncoComun.integracion;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import org.dataanaliticsent.Catalogo.internal.infraestructura.AlmacenCsvLocal;

/**
 * Sesión, CSRF, proyecto y permisos sobre el controlador real de M4 con lectura real TC13.
 * Sustituye el CTE {@code pedidos_sinteticos} por la integración con {@code CatalogoApi} y
 * {@code LecturasApi}: registra un activo real de catálogo a partir de un CSV subido por HTTP,
 * otorga concesiones TC13 sobre el activo y verifica que {@code POST .../analytics/kpis/evaluate}
 * devuelva 201 con {@code read_id}, {@code source_id} y {@code metadata_version_id}.
 *
 * <p>Todos los tests que necesitan un activo real reusan el {@code sharedAsset} descubierto una
 * sola vez en {@code @BeforeAll}: una organización y un proyecto compartidos con tres cuentas
 * (GESTOR_CATALOGO sube y descubre el CSV, ADMIN_SISTEMA concede TC13, ANALISTA_NEGOCIO evalúa).
 */
@Tag("postgres")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "server.servlet.session.cookie.secure=false", "tic.auth.login-ip-limit=500"})
class M4HttpPostgresTests {
    static final String PASSWORD = "PruebaSegura!2026";
    static final String CSV_TRES_PEDIDOS =
        "order_id,order_date,total_amount\n" +
        "P-001,2026-11-10T10:00:00Z,42.50\n" +
        "P-002,2026-11-11T10:00:00Z,44.10\n" +
        "P-003,2026-11-12T10:00:00Z,39.80\n";
    @Value("${local.server.port}") int port;
    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;
    @MockitoSpyBean AlmacenCsvLocal almacen;

    // Proyecto compartido + activo real descubierto (una sola vez en @BeforeAll).
    UUID sharedOrg;
    UUID sharedProject;
    UUID sharedAsset;
    // Cuentas del administrador y del analista (para reusar en los tests de evaluación).
    String adminEmail;
    String analistaEmail;
    UUID analistaAssignment;

    private String ruta(UUID proyecto) {
        return "/api/v1/projects/" + proyecto + "/analytics/kpis/evaluate";
    }

    private static String valida(UUID assetId) {
        return "{\"asset_id\":\"" + assetId + "\",\"kpi_codes\":[\"TICKET_PROMEDIO\"]}";
    }

    // ---------- setup compartido: 3 cuentas, 1 proyecto, 1 activo CSV real descubierto ----------

    @BeforeAll
    void setupProyectoCompartido() throws Exception {
        // Una organización y un proyecto compartidos.
        sharedOrg = UUID.randomUUID();
        sharedProject = UUID.randomUUID();
        jdbc.sql("INSERT INTO contexto.organizacion(id, name) VALUES(:id, 'M4 Compartido')")
            .param("id", sharedOrg).update();
        jdbc.sql("INSERT INTO contexto.proyecto(id, organization_id, name) VALUES(:id, :org, 'M4 Compartido')")
            .param("id", sharedProject).param("org", sharedOrg).update();

        // Tres cuentas con membresía en el mismo proyecto.
        UUID gestorUser = UUID.randomUUID(), adminUser = UUID.randomUUID(), analistaUser = UUID.randomUUID();
        String gestorEmail = gestorUser + "@example.test";
        adminEmail = adminUser + "@example.test";
        analistaEmail = analistaUser + "@example.test";
        for (Map.Entry<UUID, String> cuenta : List.of(
                Map.entry(gestorUser, gestorEmail), Map.entry(adminUser, adminEmail),
                Map.entry(analistaUser, analistaEmail))) {
            jdbc.sql("INSERT INTO identidad.usuario(id, email, display_name) VALUES(:id, :email, 'Integracion M4')")
                .param("id", cuenta.getKey()).param("email", cuenta.getValue()).update();
            jdbc.sql("INSERT INTO identidad.credencial_local(user_id, password_hash) VALUES(:id, :hash)")
                .param("id", cuenta.getKey()).param("hash", encoder.encode(PASSWORD)).update();
        }

        UUID omGestor = UUID.randomUUID(), omAdmin = UUID.randomUUID(), omAnalista = UUID.randomUUID();
        jdbc.sql("INSERT INTO contexto.membresia_organizacion(id, user_id, organization_id, assigned_by) VALUES(:id, :user, :org, :user)")
            .param("id", omGestor).param("user", gestorUser).param("org", sharedOrg).param("user", gestorUser).update();
        jdbc.sql("INSERT INTO contexto.membresia_organizacion(id, user_id, organization_id, assigned_by) VALUES(:id, :user, :org, :user)")
            .param("id", omAdmin).param("user", adminUser).param("org", sharedOrg).param("user", adminUser).update();
        jdbc.sql("INSERT INTO contexto.membresia_organizacion(id, user_id, organization_id, assigned_by) VALUES(:id, :user, :org, :user)")
            .param("id", omAnalista).param("user", analistaUser).param("org", sharedOrg).param("user", analistaUser).update();

        UUID pmGestor = UUID.randomUUID(), pmAnalista = UUID.randomUUID();
        jdbc.sql("""
            INSERT INTO contexto.membresia_proyecto(id, organization_membership_id, user_id, organization_id, project_id, assigned_by)
            VALUES(:id, :om, :user, :org, :project, :user)
            """).param("id", pmGestor).param("om", omGestor).param("user", gestorUser).param("org", sharedOrg)
            .param("project", sharedProject).param("user", gestorUser).update();
        jdbc.sql("""
            INSERT INTO contexto.membresia_proyecto(id, organization_membership_id, user_id, organization_id, project_id, assigned_by)
            VALUES(:id, :om, :user, :org, :project, :user)
            """).param("id", pmAnalista).param("om", omAnalista).param("user", analistaUser).param("org", sharedOrg)
            .param("project", sharedProject).param("user", analistaUser).update();

        // Asignaciones de rol PROJECT para gestor y analista.
        UUID gestorAssignment = UUID.randomUUID();
        analistaAssignment = UUID.randomUUID();
        jdbc.sql("""
            INSERT INTO autorizacion.asignacion_rol(id, user_id, role_id, scope_type, project_membership_id, project_id, assigned_by)
            SELECT :id, :user, id, 'PROJECT', :member, :project, :user FROM autorizacion.rol WHERE code=:role
            """).param("id", gestorAssignment).param("user", gestorUser).param("member", pmGestor)
            .param("project", sharedProject).param("role", "GESTOR_CATALOGO").update();
        jdbc.sql("""
            INSERT INTO autorizacion.asignacion_rol(id, user_id, role_id, scope_type, project_membership_id, project_id, assigned_by)
            SELECT :id, :user, id, 'PROJECT', :member, :project, :user FROM autorizacion.rol WHERE code=:role
            """).param("id", analistaAssignment).param("user", analistaUser).param("member", pmAnalista)
            .param("project", sharedProject).param("role", "ANALISTA_NEGOCIO").update();

        // ADMIN_SISTEMA necesita asignación PLATFORM para poder conceder TC13 sobre activos.
        jdbc.sql("""
            INSERT INTO autorizacion.asignacion_rol(id, user_id, role_id, scope_type, assigned_by)
            SELECT :id, :user, id, 'PLATFORM', :user FROM autorizacion.rol WHERE code='ADMIN_SISTEMA'
            """).param("id", UUID.randomUUID()).param("user", adminUser).param("user", adminUser).update();

        // Alcance PROJECT para gestor y analista.
        jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id, role_assignment_id, project_id, resource_scope) VALUES(:id, :assignment, :project, 'PROJECT')")
            .param("id", UUID.randomUUID()).param("assignment", gestorAssignment).param("project", sharedProject).update();
        jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id, role_assignment_id, project_id, resource_scope) VALUES(:id, :assignment, :project, 'PROJECT')")
            .param("id", UUID.randomUUID()).param("assignment", analistaAssignment).param("project", sharedProject).update();

        // 1) GESTOR_CATALOGO sube el CSV real, crea la fuente, la activa y descubre -> sharedAsset.
        try (var b = new Browser()) {
            assertEquals(200, b.login(gestorEmail, PASSWORD).statusCode());
            UUID fileId = upload(b, sharedProject, CSV_TRES_PEDIDOS);
            UUID sourceId = source(b, sharedProject, fileId);
            enable(b, sharedProject, sourceId);
            var t = b.csrf();
            var r = b.request("POST", sources(sharedProject) + "/" + sourceId + "/csv-discoveries",
                "{\"expected_revision\":" + 1 + "}", "application/json",
                Map.of((String) t.get("header_name"), (String) t.get("token")));
            assertEquals(201, r.statusCode(), r.body());
            sharedAsset = UUID.fromString((String) data(r).get("asset_id"));
        }

        // 2) ADMIN_SISTEMA concede tc13.reads.create + tc13.content.read sobre sharedAsset a la asignación del analista.
        try (var admin = new Browser()) {
            assertEquals(200, admin.login(adminEmail, PASSWORD).statusCode());
            var t = admin.csrf();
            var body = json.writeValueAsString(Map.of(
                "assignment_id", analistaAssignment,
                "resource_scope", "ASSET",
                "resource_id", sharedAsset,
                "permissions", List.of("tc13.reads.create", "tc13.content.read"),
                "reason", "Concesión TC13 para evaluación M4"));
            var r = admin.request("POST", grants(sharedOrg, sharedProject), body, "application/json",
                Map.of((String) t.get("header_name"), (String) t.get("token")));
            assertEquals(201, r.statusCode(), r.body());
        }
    }

    // ---------- helpers HTTP sobre el proyecto compartido ----------

    private String files(UUID project) {
        return "/api/v1/projects/" + project + "/csv-files";
    }

    private String sources(UUID project) {
        return "/api/v1/projects/" + project + "/sources";
    }

    private String discovery(UUID project, UUID source) {
        return sources(project) + "/" + source + "/csv-discoveries";
    }

    private String grants(UUID org, UUID project) {
        return "/api/v1/organizations/" + org + "/projects/" + project + "/content-grants";
    }

    private UUID upload(Browser b, UUID project, String csv) throws Exception {
        var t = b.csrf();
        var r = b.request("POST", files(project), csv, "text/csv; charset=utf-8",
            Map.of((String) t.get("header_name"), (String) t.get("token")));
        assertEquals(201, r.statusCode(), r.body());
        return UUID.fromString((String) data(r).get("id"));
    }

    private UUID source(Browser b, UUID project, UUID file) throws Exception {
        var t = b.csrf();
        var body = json.writeValueAsString(Map.of(
            "name", "CSV de prueba", "type", "csv", "reason", "Registrar archivo",
            "configuration", Map.of("file_ref", file.toString(), "encoding", "utf-8", "delimiter", ",")));
        var r = b.request("POST", sources(project), body, "application/json",
            Map.of((String) t.get("header_name"), (String) t.get("token")));
        assertEquals(201, r.statusCode(), r.body());
        return UUID.fromString((String) data(r).get("id"));
    }

    private void enable(Browser b, UUID project, UUID source) throws Exception {
        var t = b.csrf();
        var r = b.request("POST", sources(project) + "/" + source + "/activations",
            "{\"expected_revision\":0,\"reason\":\"Probar CSV\"}", "application/json",
            Map.of((String) t.get("header_name"), (String) t.get("token")));
        assertEquals(200, r.statusCode(), r.body());
    }

    @Test void anonimoYCsrfSeControlanEnLasRutasExactas() throws Exception {
        try (var b = new Browser()) {
            assertEquals(401, b.get("/api/v1/analitica/ping").statusCode());
            assertEquals(403, b.request("POST", ruta(UUID.randomUUID()), "{}", "application/json", Map.of()).statusCode());
            assertEquals(401, b.postJson(ruta(UUID.randomUUID()), "{}", b.csrf()).statusCode());
        }
    }

    @Test void sesionAnalistaUsaProyectoYRevocacionActuales() throws Exception {
        // Usuario ANALISTA_NEGOCIO dedicado en el proyecto compartido, con concesión TC13 sobre sharedAsset.
        String dedicEmail = UUID.randomUUID() + "@example.test";
        UUID dedicUser = UUID.randomUUID();
        jdbc.sql("INSERT INTO identidad.usuario(id, email, display_name) VALUES(:id, :email, 'Integracion M4')")
            .param("id", dedicUser).param("email", dedicEmail).update();
        jdbc.sql("INSERT INTO identidad.credencial_local(user_id, password_hash) VALUES(:id, :hash)")
            .param("id", dedicUser).param("hash", encoder.encode(PASSWORD)).update();
        UUID om = UUID.randomUUID(), pm = UUID.randomUUID(), assignment = UUID.randomUUID();
        jdbc.sql("INSERT INTO contexto.membresia_organizacion(id, user_id, organization_id, assigned_by) VALUES(:id, :user, :org, :user)")
            .param("id", om).param("user", dedicUser).param("org", sharedOrg).param("user", dedicUser).update();
        jdbc.sql("INSERT INTO contexto.membresia_proyecto(id, organization_membership_id, user_id, organization_id, project_id, assigned_by) VALUES(:id, :om, :user, :org, :project, :user)")
            .param("id", pm).param("om", om).param("user", dedicUser).param("org", sharedOrg).param("project", sharedProject)
            .param("user", dedicUser).update();
        jdbc.sql("""
            INSERT INTO autorizacion.asignacion_rol(id, user_id, role_id, scope_type, project_membership_id, project_id, assigned_by)
            SELECT :id, :user, id, 'PROJECT', :member, :project, :user FROM autorizacion.rol WHERE code=:role
            """).param("id", assignment).param("user", dedicUser).param("member", pm).param("project", sharedProject)
            .param("role", "ANALISTA_NEGOCIO").update();
        jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id, role_assignment_id, project_id, resource_scope) VALUES(:id, :assignment, :project, 'PROJECT')")
            .param("id", UUID.randomUUID()).param("assignment", assignment).param("project", sharedProject).update();

        // ADMIN_SISTEMA concede tc13.reads.create + tc13.content.read sobre sharedAsset a la asignación dedicada.
        try (var admin = new Browser()) {
            assertEquals(200, admin.login(adminEmail, PASSWORD).statusCode());
            var t = admin.csrf();
            var body = json.writeValueAsString(Map.of(
                "assignment_id", assignment,
                "resource_scope", "ASSET",
                "resource_id", sharedAsset,
                "permissions", List.of("tc13.reads.create", "tc13.content.read"),
                "reason", "Concesión TC13 dedicada para prueba de revocación"));
            var r = admin.request("POST", grants(sharedOrg, sharedProject), body, "application/json",
                Map.of((String) t.get("header_name"), (String) t.get("token")));
            assertEquals(201, r.statusCode(), r.body());
        }

        try (var b = new Browser()) {
            assertEquals(200, b.login(dedicEmail, PASSWORD).statusCode());
            assertEquals(200, b.get("/api/v1/analitica/ping").statusCode());
            var token = b.csrf();
            assertEquals(403, b.request("POST", ruta(sharedProject), "{}", "application/json", Map.of()).statusCode());
            // 201 inicial lee el CSV real ya descubierto en el proyecto compartido.
            assertEquals(201, b.postJson(ruta(sharedProject), valida(sharedAsset), token).statusCode());
            assertEquals(403, b.postJson(ruta(UUID.randomUUID()), "{}", token).statusCode());
            // Revoca la asignación dedicada: no se reactiva.
            jdbc.sql("UPDATE autorizacion.asignacion_rol SET status='inactive', revoked_at=now() WHERE id=:id")
                .param("id", assignment).update();
            assertEquals(403, b.postJson(ruta(sharedProject), "{}", token).statusCode());
        }
    }

    @Test void rolCatalogoNoEvaluaKpisNiSeAbrenRutasVecinas() throws Exception {
        var f = fixture("GESTOR_CATALOGO");
        try (var b = new Browser()) {
            assertEquals(200, b.login(f.email(), PASSWORD).statusCode());
            var token = b.csrf();
            assertEquals(403, b.postJson(ruta(f.project()), valida(f.asset()), token).statusCode());
            assertEquals(403, b.get("/api/v1/analitica/ping/extra").statusCode());
            assertEquals(403, b.postJson(ruta(f.project()) + "/extra", "{}", token).statusCode());
            assertEquals(403, b.get(ruta(f.project())).statusCode());
        }
    }

    @Test void proyectoArchivadoNoPermiteEvaluacionM4() throws Exception {
        // Proyecto aislado propio: no toca sharedProject.
        Isolated iso = proyectoAisladoConAnalistaTC13();
        try (var b = new Browser()) {
            assertEquals(200, b.login(iso.analistaEmail(), PASSWORD).statusCode());
            var token = b.csrf();
            // 201 inicial en el proyecto aislado.
            assertEquals(201, b.postJson(ruta(iso.project()), valida(iso.asset()), token).statusCode());
            jdbc.sql("UPDATE contexto.proyecto SET status='archived' WHERE id=:id").param("id", iso.project()).update();
            assertEquals(403, b.postJson(ruta(iso.project()), "{}", token).statusCode());
        }
    }

    @Test void analistaSinConcesionTc13Recibe403() throws Exception {
        // ANALISTA_NEGOCIO en sharedProject SIN concesiones de contenido sobre sharedAsset.
        String dedicEmail = UUID.randomUUID() + "@example.test";
        UUID dedicUser = UUID.randomUUID();
        jdbc.sql("INSERT INTO identidad.usuario(id, email, display_name) VALUES(:id, :email, 'Integracion M4')")
            .param("id", dedicUser).param("email", dedicEmail).update();
        jdbc.sql("INSERT INTO identidad.credencial_local(user_id, password_hash) VALUES(:id, :hash)")
            .param("id", dedicUser).param("hash", encoder.encode(PASSWORD)).update();
        UUID om = UUID.randomUUID(), pm = UUID.randomUUID(), assignment = UUID.randomUUID();
        jdbc.sql("INSERT INTO contexto.membresia_organizacion(id, user_id, organization_id, assigned_by) VALUES(:id, :user, :org, :user)")
            .param("id", om).param("user", dedicUser).param("org", sharedOrg).param("user", dedicUser).update();
        jdbc.sql("INSERT INTO contexto.membresia_proyecto(id, organization_membership_id, user_id, organization_id, project_id, assigned_by) VALUES(:id, :om, :user, :org, :project, :user)")
            .param("id", pm).param("om", om).param("user", dedicUser).param("org", sharedOrg).param("project", sharedProject)
            .param("user", dedicUser).update();
        jdbc.sql("""
            INSERT INTO autorizacion.asignacion_rol(id, user_id, role_id, scope_type, project_membership_id, project_id, assigned_by)
            SELECT :id, :user, id, 'PROJECT', :member, :project, :user FROM autorizacion.rol WHERE code=:role
            """).param("id", assignment).param("user", dedicUser).param("member", pm).param("project", sharedProject)
            .param("role", "ANALISTA_NEGOCIO").update();
        jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id, role_assignment_id, project_id, resource_scope) VALUES(:id, :assignment, :project, 'PROJECT')")
            .param("id", UUID.randomUUID()).param("assignment", assignment).param("project", sharedProject).update();

        try (var b = new Browser()) {
            assertEquals(200, b.login(dedicEmail, PASSWORD).statusCode());
            var token = b.csrf();
            // Sin concesiones de contenido sobre sharedAsset: 403.
            assertEquals(403, b.postJson(ruta(sharedProject), valida(sharedAsset), token).statusCode());
        }
    }

    @Test void activoInexistenteDevuelve404SinRevelarExistencia() throws Exception {
        var f = fixture("ANALISTA_NEGOCIO");
        try (var b = new Browser()) {
            assertEquals(200, b.login(f.email(), PASSWORD).statusCode());
            var token = b.csrf();
            assertEquals(404, b.postJson(ruta(f.project()), valida(UUID.randomUUID()), token).statusCode());
        }
    }

    @Test void lecturaRealCsvCon3PedidosDevuelveTicketPromedioYRecibo() throws Exception {
        // El activo real ya fue descubierto por el gestor en @BeforeAll; el analista tiene concesión TC13.
        try (var b = new Browser()) {
            assertEquals(200, b.login(analistaEmail, PASSWORD).statusCode());
            var token = b.csrf();
            var eval = b.postJson(ruta(sharedProject), valida(sharedAsset), token);
            assertEquals(201, eval.statusCode(), eval.body());
            Map<String, Object> datos = (Map<String, Object>) body(eval).get("data");
            assertNotNull(datos.get("read_id"), "read_id no debe ser nulo");
            assertNotNull(datos.get("source_id"), "source_id no debe ser nulo");
            assertNotNull(datos.get("metadata_version_id"), "metadata_version_id no debe ser nulo");
            // asset_id viaja como String en el contrato; comparar contra d.asset().toString().
            assertEquals(sharedAsset.toString(), datos.get("asset_id"));
            assertEquals("completed", datos.get("execution_state"));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> resultados = (List<Map<String, Object>>) datos.get("results");
            Map<String, Object> ticket = resultados.stream()
                .filter(rr -> "TICKET_PROMEDIO".equals(rr.get("kpi_code"))).findFirst().orElseThrow();
            assertEquals("ok", ticket.get("status"));
            assertEquals(new java.math.BigDecimal("42.13"),
                new java.math.BigDecimal(ticket.get("value").toString()));
        }
    }

    // ---------- creación de un proyecto aislado con analista y concesión TC13 ----------

    private Isolated proyectoAisladoConAnalistaTC13() throws Exception {
        UUID org = UUID.randomUUID(), project = UUID.randomUUID();
        UUID gestorUser = UUID.randomUUID(), adminUser = UUID.randomUUID(), analistaUser = UUID.randomUUID();
        String gestorEmail = gestorUser + "@example.test";
        String adminEmailIso = adminUser + "@example.test";
        String analistaEmail = analistaUser + "@example.test";
        for (Map.Entry<UUID, String> cuenta : List.of(
                Map.entry(gestorUser, gestorEmail), Map.entry(adminUser, adminEmailIso),
                Map.entry(analistaUser, analistaEmail))) {
            jdbc.sql("INSERT INTO identidad.usuario(id, email, display_name) VALUES(:id, :email, 'Integracion M4')")
                .param("id", cuenta.getKey()).param("email", cuenta.getValue()).update();
            jdbc.sql("INSERT INTO identidad.credencial_local(user_id, password_hash) VALUES(:id, :hash)")
                .param("id", cuenta.getKey()).param("hash", encoder.encode(PASSWORD)).update();
        }

        jdbc.sql("INSERT INTO contexto.organizacion(id, name) VALUES(:id, 'M4 Aislado')").param("id", org).update();
        jdbc.sql("INSERT INTO contexto.proyecto(id, organization_id, name) VALUES(:id, :org, 'M4 Aislado')")
            .param("id", project).param("org", org).update();

        UUID omGestor = UUID.randomUUID(), omAnalista = UUID.randomUUID(), omAdmin = UUID.randomUUID();
        jdbc.sql("INSERT INTO contexto.membresia_organizacion(id, user_id, organization_id, assigned_by) VALUES(:id, :user, :org, :user)")
            .param("id", omGestor).param("user", gestorUser).param("org", org).param("user", gestorUser).update();
        jdbc.sql("INSERT INTO contexto.membresia_organizacion(id, user_id, organization_id, assigned_by) VALUES(:id, :user, :org, :user)")
            .param("id", omAnalista).param("user", analistaUser).param("org", org).param("user", analistaUser).update();
        jdbc.sql("INSERT INTO contexto.membresia_organizacion(id, user_id, organization_id, assigned_by) VALUES(:id, :user, :org, :user)")
            .param("id", omAdmin).param("user", adminUser).param("org", org).param("user", adminUser).update();

        UUID pmGestor = UUID.randomUUID(), pmAnalista = UUID.randomUUID();
        jdbc.sql("""
            INSERT INTO contexto.membresia_proyecto(id, organization_membership_id, user_id, organization_id, project_id, assigned_by)
            VALUES(:id, :om, :user, :org, :project, :user)
            """).param("id", pmGestor).param("om", omGestor).param("user", gestorUser).param("org", org)
            .param("project", project).param("user", gestorUser).update();
        jdbc.sql("""
            INSERT INTO contexto.membresia_proyecto(id, organization_membership_id, user_id, organization_id, project_id, assigned_by)
            VALUES(:id, :om, :user, :org, :project, :user)
            """).param("id", pmAnalista).param("om", omAnalista).param("user", analistaUser).param("org", org)
            .param("project", project).param("user", analistaUser).update();

        UUID asgGestor = UUID.randomUUID(), asgAnalista = UUID.randomUUID();
        jdbc.sql("""
            INSERT INTO autorizacion.asignacion_rol(id, user_id, role_id, scope_type, project_membership_id, project_id, assigned_by)
            SELECT :id, :user, id, 'PROJECT', :member, :project, :user FROM autorizacion.rol WHERE code=:role
            """).param("id", asgGestor).param("user", gestorUser).param("member", pmGestor).param("project", project)
            .param("role", "GESTOR_CATALOGO").update();
        jdbc.sql("""
            INSERT INTO autorizacion.asignacion_rol(id, user_id, role_id, scope_type, project_membership_id, project_id, assigned_by)
            SELECT :id, :user, id, 'PROJECT', :member, :project, :user FROM autorizacion.rol WHERE code=:role
            """).param("id", asgAnalista).param("user", analistaUser).param("member", pmAnalista).param("project", project)
            .param("role", "ANALISTA_NEGOCIO").update();

        // ADMIN_SISTEMA necesita asignación PLATFORM para poder conceder TC13 sobre activos.
        jdbc.sql("""
            INSERT INTO autorizacion.asignacion_rol(id, user_id, role_id, scope_type, assigned_by)
            SELECT :id, :user, id, 'PLATFORM', :user FROM autorizacion.rol WHERE code='ADMIN_SISTEMA'
            """).param("id", UUID.randomUUID()).param("user", adminUser).param("user", adminUser).update();

        jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id, role_assignment_id, project_id, resource_scope) VALUES(:id, :assignment, :project, 'PROJECT')")
            .param("id", UUID.randomUUID()).param("assignment", asgGestor).param("project", project).update();
        jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id, role_assignment_id, project_id, resource_scope) VALUES(:id, :assignment, :project, 'PROJECT')")
            .param("id", UUID.randomUUID()).param("assignment", asgAnalista).param("project", project).update();

        // Gestor sube CSV, crea fuente, activa y descubre -> asset.
        UUID asset;
        try (var b = new Browser()) {
            assertEquals(200, b.login(gestorEmail, PASSWORD).statusCode());
            UUID fileId = upload(b, project, CSV_TRES_PEDIDOS);
            UUID sourceId = source(b, project, fileId);
            enable(b, project, sourceId);
            var t = b.csrf();
            var r = b.request("POST", sources(project) + "/" + sourceId + "/csv-discoveries",
                "{\"expected_revision\":" + 1 + "}", "application/json",
                Map.of((String) t.get("header_name"), (String) t.get("token")));
            assertEquals(201, r.statusCode(), r.body());
            asset = UUID.fromString((String) data(r).get("asset_id"));
        }

        // Admin concede tc13.reads.create + tc13.content.read sobre el asset a la asignación del analista.
        try (var admin = new Browser()) {
            assertEquals(200, admin.login(adminEmailIso, PASSWORD).statusCode());
            var t = admin.csrf();
            var body = json.writeValueAsString(Map.of(
                "assignment_id", asgAnalista,
                "resource_scope", "ASSET",
                "resource_id", asset,
                "permissions", List.of("tc13.reads.create", "tc13.content.read"),
                "reason", "Concesión TC13 proyecto aislado"));
            var r = admin.request("POST", grants(org, project), body, "application/json",
                Map.of((String) t.get("header_name"), (String) t.get("token")));
            assertEquals(201, r.statusCode(), r.body());
        }

        return new Isolated(org, project, asset, analistaEmail);
    }

    // ---------- patrón real de subida/discover/lectura de CSV (M1) para fixtures independientes ----------

    private Fixture fixture(String role) throws Exception {
        UUID user = UUID.randomUUID(), org = UUID.randomUUID(), project = UUID.randomUUID(),
            om = UUID.randomUUID(), pm = UUID.randomUUID(), assignment = UUID.randomUUID();
        String email = user + "@example.test";
        jdbc.sql("INSERT INTO identidad.usuario(id, email, display_name) VALUES(:id, :email, 'Integracion M4')")
            .param("id", user).param("email", email).update();
        jdbc.sql("INSERT INTO identidad.credencial_local(user_id, password_hash) VALUES(:id, :hash)")
            .param("id", user).param("hash", encoder.encode(PASSWORD)).update();
        jdbc.sql("INSERT INTO contexto.organizacion(id, name) VALUES(:id, 'M4')").param("id", org).update();
        jdbc.sql("INSERT INTO contexto.proyecto(id, organization_id, name) VALUES(:id, :org, 'M4')")
            .param("id", project).param("org", org).update();
        jdbc.sql("INSERT INTO contexto.membresia_organizacion(id, user_id, organization_id, assigned_by) VALUES(:id, :user, :org, :user)")
            .param("id", om).param("user", user).param("org", org).update();
        jdbc.sql("INSERT INTO contexto.membresia_proyecto(id, organization_membership_id, user_id, organization_id, project_id, assigned_by) VALUES(:id, :om, :user, :org, :project, :user)")
            .param("id", pm).param("om", om).param("user", user).param("org", org).param("project", project).update();
        jdbc.sql("""
            INSERT INTO autorizacion.asignacion_rol(id, user_id, role_id, scope_type, project_membership_id, project_id, assigned_by)
            SELECT :id, :user, id, 'PROJECT', :member, :project, :user FROM autorizacion.rol WHERE code=:role
            """).param("id", assignment).param("user", user).param("member", pm).param("project", project)
            .param("role", role).update();
        jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id, role_assignment_id, project_id, resource_scope) VALUES(:id, :assignment, :project, 'PROJECT')")
            .param("id", UUID.randomUUID()).param("assignment", assignment).param("project", project).update();

        // Activo real de catálogo (V64/V1): fuente + versión + activo + 3 campos requeridos por TICKET_PROMEDIO.
        UUID source = UUID.randomUUID(), asset = UUID.randomUUID(), version = UUID.randomUUID();
        jdbc.sql("""
            INSERT INTO catalogo.fuente(id, project_id, name, type, status, connection_configuration, created_by, created_at, updated_at)
            VALUES (:source, :project, 'Origen M4', 'csv', 'enabled', '{}'::jsonb, :actor, now(), now())
            """).param("source", source).param("project", project).param("actor", user).update();
        jdbc.sql("""
            INSERT INTO versionado.version_recurso(id, project_id, resource_type, resource_id, number, created_at, actor_type, actor_id, reason, representation_version, state_payload, content_hash)
            VALUES (:version, :project, 'catalogo.activo', :asset, 1, now(), 'USER', :actor, 'Fixture M4', 1, '{}'::jsonb, repeat('0', 64))
            """).param("version", version).param("project", project).param("asset", asset).param("actor", user).update();
        jdbc.sql("""
            INSERT INTO catalogo.activo(id, project_id, source_id, name, kind, origin_object_path, status, structure_origin,
                current_metadata_version_id, last_discovery_at, updated_at)
            VALUES (:asset, :project, :source, 'pedidos', 'csv_dataset', 'pedidos.csv', 'active', 'declared',
                :version, now(), now())
            """).param("asset", asset).param("project", project).param("source", source).param("version", version).update();
        jdbc.sql("""
            INSERT INTO catalogo.campo(id, project_id, asset_id, name, path, position, native_type, logical_type, nullable, business_description, synonyms, status)
            VALUES (:id1, :project, :asset, 'order_id', 'order_id', 1, 'text', 'string', false, null, '{}', 'active'),
                   (:id2, :project, :asset, 'order_date', 'order_date', 2, 'text', 'datetime', false, null, '{}', 'active'),
                   (:id3, :project, :asset, 'total_amount', 'total_amount', 3, 'text', 'number', false, null, '{}', 'active')
            """).param("id1", UUID.randomUUID()).param("id2", UUID.randomUUID()).param("id3", UUID.randomUUID())
            .param("project", project).param("asset", asset).update();

        // Concesión TC13 sobre el activo: lectura acotada y contenido empresarial.
        jdbc.sql("""
            INSERT INTO autorizacion.concesion_contenido(
                id, role_assignment_id, project_id, permission_code, resource_scope, source_id, asset_id,
                assigned_by, assigned_at, status)
            VALUES (:id, :assignment, :project, 'tc13.reads.create', 'ASSET', :source, :asset, :actor, now(), 'active'),
                   (:id2, :assignment, :project, 'tc13.content.read', 'ASSET', :source, :asset, :actor, now(), 'active')
            """)
            .param("id", UUID.randomUUID()).param("id2", UUID.randomUUID()).param("assignment", assignment)
            .param("project", project).param("source", source).param("asset", asset)
            .param("actor", user).update();

        return new Fixture(email, org, project, assignment, asset);
    }

    private record Fixture(String email, UUID org, UUID project, UUID assignment, UUID asset) {
    }

    private record Isolated(UUID org, UUID project, UUID asset, String analistaEmail) {
    }

    private Browser sesion(Fixture f) throws Exception {
        var b = new Browser();
        assertEquals(200, b.login(f.email(), PASSWORD).statusCode());
        return b;
    }

    private UUID upload(Browser b, Fixture f, String csv) throws Exception {
        var t = b.csrf();
        var r = b.request("POST", files(f), csv, "text/csv; charset=utf-8",
            Map.of((String) t.get("header_name"), (String) t.get("token")));
        assertEquals(201, r.statusCode(), r.body());
        return UUID.fromString((String) data(r).get("id"));
    }

    private UUID source(Browser b, Fixture f, UUID file) throws Exception {
        var t = b.csrf();
        var body = json.writeValueAsString(Map.of(
            "name", "CSV de prueba", "type", "csv", "reason", "Registrar archivo",
            "configuration", Map.of("file_ref", file.toString(), "encoding", "utf-8", "delimiter", ",")));
        var r = b.request("POST", sources(f), body, "application/json",
            Map.of((String) t.get("header_name"), (String) t.get("token")));
        assertEquals(201, r.statusCode(), r.body());
        return UUID.fromString((String) data(r).get("id"));
    }

    private String files(Fixture f) {
        return "/api/v1/projects/" + f.project() + "/csv-files";
    }

    private String sources(Fixture f) {
        return "/api/v1/projects/" + f.project() + "/sources";
    }

    private String discovery(Fixture f, UUID source) {
        return sources(f) + "/" + source + "/csv-discoveries";
    }

    private String grants(Fixture f) {
        return "/api/v1/organizations/" + f.org() + "/projects/" + f.project() + "/content-grants";
    }

    private void enable(Browser b, Fixture f, UUID source) throws Exception {
        var t = b.csrf();
        var r = b.request("POST", sources(f) + "/" + source + "/activations",
            "{\"expected_revision\":0,\"reason\":\"Probar CSV\"}", "application/json",
            Map.of((String) t.get("header_name"), (String) t.get("token")));
        assertEquals(200, r.statusCode(), r.body());
    }

    private HttpResponse<String> discover(Browser b, Fixture f, UUID source, long rev) throws Exception {
        var t = b.csrf();
        return b.request("POST", discovery(f, source), "{\"expected_revision\":" + rev + "}", "application/json",
            Map.of((String) t.get("header_name"), (String) t.get("token")));
    }

    private Dataset dataset(Browser b, Fixture f, String csv) throws Exception {
        UUID file = upload(b, f, csv);
        UUID sourceId = source(b, f, file);
        enable(b, f, sourceId);
        var result = discover(b, f, sourceId, 1);
        assertEquals(201, result.statusCode(), result.body());
        Map<String, Object> d = data(result);
        UUID asset = UUID.fromString((String) d.get("asset_id"));
        UUID version = UUID.fromString((String) d.get("metadata_version_id"));
        List<UUID> fields = jdbc.sql("SELECT id FROM catalogo.campo WHERE asset_id=:id ORDER BY position")
            .param("id", asset).query(UUID.class).list();
        return new Dataset(sourceId, asset, version, fields);
    }

    private record Dataset(UUID source, UUID asset, UUID version, List<UUID> fields) {
    }

    private Map<String, Object> body(HttpResponse<String> r) {
        return json.readValue(r.body(), new TypeReference<Map<String, Object>>() {});
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> data(HttpResponse<String> r) {
        return (Map<String, Object>) body(r).get("data");
    }

    private static String form(String email, String password) {
        return "email=" + URLEncoder.encode(email, StandardCharsets.UTF_8) + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8);
    }

    private class Browser implements AutoCloseable {
        final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).connectTimeout(Duration.ofSeconds(5)).build();

        HttpResponse<String> request(String method, String path, String value, String type, Map<String, String> headers) throws Exception {
            var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(20));
            if (type != null) {
                builder.header("Content-Type", type);
            }
            headers.forEach(builder::header);
            builder.method(method, value == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(value));
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> get(String path) throws Exception {
            return request("GET", path, null, null, Map.of());
        }

        Map<String, Object> csrf() throws Exception {
            var r = get("/api/v1/auth/csrf");
            assertEquals(200, r.statusCode());
            return data(r);
        }

        HttpResponse<String> login(String email, String password) throws Exception {
            return login(email, password, csrf());
        }

        HttpResponse<String> login(String email, String password, Map<String, Object> token) throws Exception {
            return postForm("/api/v1/auth/login", "email=" + URLEncoder.encode(email, StandardCharsets.UTF_8) + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8), token);
        }

        HttpResponse<String> postForm(String path, String value, Map<String, Object> token) throws Exception {
            return request("POST", path, value, "application/x-www-form-urlencoded",
                token == null ? Map.of() : Map.of((String) token.get("header_name"), (String) token.get("token")));
        }

        HttpResponse<String> postJson(String path, String value, Map<String, Object> token) throws Exception {
            return request("POST", path, value, "application/json",
                Map.of((String) token.get("header_name"), (String) token.get("token")));
        }

        public void close() {
            client.close();
        }
    }
}
