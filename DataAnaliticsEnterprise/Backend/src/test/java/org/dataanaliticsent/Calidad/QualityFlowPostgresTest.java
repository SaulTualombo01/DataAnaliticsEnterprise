package org.dataanaliticsent.Calidad;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.dataanaliticsent.Calidad.Aplicacion.CsvQualityService;
import org.dataanaliticsent.Calidad.Aplicacion.RuleRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@Tag("postgres")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.servlet.session.cookie.secure=false", "tic.auth.login-ip-limit=2000", "m2.worker.enabled=false",
        "m2.csv.key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
class QualityFlowPostgresTest {
    private static final String PASSWORD = "Frase sintetica de calidad 2026";
    private static final String CSV = "id,correo,edad\n1,ana@example.test,20\n1,,200\n2,luis@example.test,25\n";
    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder encoder;
    @Autowired CsvQualityService csv;
    @Autowired RuleRepository ruleRepository;
    @Autowired Clock clock;
    record Context(UUID org, UUID project) { }
    record Account(UUID user, UUID assignment, String email) { }

    @Test void flujoHttpConservaDosDimensionesYNoPublicaEvidenciaEnElListado() throws Exception {
        Context context = context(); Account account = account(context, "ANALISTA_CALIDAD");
        try (var browser = new Browser(account)) {
            String base = base(context);
            Map<String, Object> asset = data(browser.upload(base, CSV));
            Map<String, Object> unique = createRule(browser, base, asset, "UNIQUE_KEY", "UNIQUENESS", "id");
            Map<String, Object> valid = createRule(browser, base, asset, "EMAIL", "VALIDITY", "correo");
            var first = await(browser, base, submit(browser, base, asset, unique, UUID.randomUUID()));
            var second = await(browser, base, submit(browser, base, asset, valid, UUID.randomUUID()));
            assertEquals("COMPLETED", first.get("state")); assertEquals("COMPLETED", second.get("state"));
            var overview = data(browser.get(base + "/assets/" + asset.get("id") + "/quality-overview"));
            assertEquals(2, object(overview.get("dimension_evaluations")).size());
            assertTrue(object(overview.get("dimension_evaluations")).keySet().containsAll(List.of("UNIQUENESS", "VALIDITY")));
            var results = list(overview.get("results"));
            assertEquals(2, results.size());
            assertTrue(results.stream().allMatch(result -> ((Number) result.get("numerator")).longValue() == 2 && ((Number) result.get("denominator")).longValue() == 3));
            var response = browser.get(base + "/quality-incidents");
            assertEquals(200, response.statusCode()); assertFalse(response.body().contains("ana@example.test"));
            assertFalse(response.body().contains("values")); assertFalse(response.body().contains("ciphertext"));
            assertEquals(422, browser.get(base + "/quality-incidents?state=OPEN").statusCode());
            assertEquals(422, browser.get(base + "/quality-evaluations?state=DESCONOCIDO").statusCode());
            var incident = list(body(response).get("data")).getFirst();
            assertEquals("3", incident.get("record_reference"));
            var evidence = browser.get(base + "/quality-incidents/" + incident.get("id") + "/evidence");
            assertEquals(true, data(evidence).get("available"));
            assertEquals(1, object(data(evidence).get("values")).size());
            assertEquals("no-store", evidence.headers().firstValue("Cache-Control").orElseThrow());
            assertEquals(1L, jdbc.sql("SELECT count(*) FROM m2.audit_events WHERE project_id=:p AND action='evidence.read'").param("p", context.project()).query(Long.class).single());
        }
    }

    @Test void csvIdenticoSeReutilizaYLosValoresSeGuardanCifrados() throws Exception {
        Context context = context();
        try (var browser = new Browser(account(context, "ANALISTA_CALIDAD"))) {
            var first = data(browser.upload(base(context), CSV));
            var second = data(browser.upload(base(context), CSV));
            assertEquals(first.get("id"), second.get("id")); assertEquals(true, second.get("import_reused"));
            String encrypted = jdbc.sql("SELECT data_ciphertext FROM m2.csv_inputs WHERE project_id=:p AND id=:id")
                    .param("p", context.project()).param("id", UUID.fromString(first.get("id").toString())).query(String.class).single();
            assertFalse(encrypted.contains("ana@example.test")); assertTrue(encrypted.startsWith("v1:"));
            assertEquals(1, list(body(browser.get(base(context) + "/quality-assets")).get("data")).size());
        }
    }

    @Test void lectorNoPuedeEscribirNiLeerEvidenciaYSeAutorizaAntesDeDeserializar() throws Exception {
        Context context = context();
        try (var owner = new Browser(account(context, "ANALISTA_CALIDAD")); var reader = new Browser(account(context, "ANALISTA_NEGOCIO"))) {
            String base = base(context); var asset = data(owner.upload(base, CSV));
            assertEquals(200, reader.get(base + "/quality-assets").statusCode());
            assertEquals(403, reader.write("POST", base + "/quality-rules", "{JSON deliberadamente inválido", Map.of()).statusCode());
            assertEquals(403, reader.write("POST", base.replace(context.project().toString(), context.project().toString().toUpperCase(java.util.Locale.ROOT)) + "/quality-rules", "{", Map.of()).statusCode());
            assertEquals(403, reader.write("POST", base + "/quality-evaluations", "{", Map.of()).statusCode());
            assertEquals(403, reader.write("POST", base + "/quality-rules/no-es-un-uuid/versions", "{", Map.of()).statusCode());
            assertEquals(403, reader.get(base + "/quality-incidents/" + UUID.randomUUID() + "/evidence").statusCode());
            assertEquals(403, reader.write("PUT", base + "/quality-rules/" + UUID.randomUUID(), "{}", Map.of()).statusCode());
            assertEquals(403, reader.get(base + "/quality-rules/" + asset.get("id") + "/inventado").statusCode());
        }
    }

    @Test void revocarElRolBloqueaLaMismaSesionYUnProyectoAjenoNoSeMezcla() throws Exception {
        Context owner = context(), other = context(); Account account = account(owner, "ANALISTA_CALIDAD");
        try (var browser = new Browser(account); var stranger = new Browser(account(other, "ANALISTA_CALIDAD"))) {
            var asset = data(browser.upload(base(owner), CSV));
            assertEquals(403, browser.get(base(other) + "/quality-assets").statusCode());
            assertEquals(404, stranger.get(base(other) + "/assets/" + asset.get("id") + "/quality-overview").statusCode());
            jdbc.sql("UPDATE autorizacion.asignacion_rol SET status='inactive',revoked_at=now() WHERE id=:id").param("id", account.assignment()).update();
            assertEquals(403, browser.get(base(owner) + "/quality-assets").statusCode());
        }
    }

    @Test void idempotenciaYVersionesImpidenEvaluarUnaConfiguracionDistinta() throws Exception {
        Context context = context();
        try (var browser = new Browser(account(context, "ANALISTA_CALIDAD"))) {
            String base = base(context); var asset = data(browser.upload(base, CSV));
            var rule = createRule(browser, base, asset, "UNIQUE_KEY", "UNIQUENESS", "id");
            UUID key = UUID.randomUUID(); var first = submit(browser, base, asset, rule, key); await(browser, base, first);
            var replay = submit(browser, base, asset, rule, key); assertEquals(first.get("id"), replay.get("id"));
            var version = object(rule.get("current_version"));
            Map<String, Object> newVersion = Map.of("dimension", "UNIQUENESS", "definition", Map.of("kind", "UNIQUE_KEY", "fields", List.of("id")), "threshold", 50, "minimum_coverage", 100, "critical", false);
            assertEquals(201, browser.write("POST", base + "/quality-rules/" + rule.get("id") + "/versions", json.writeValueAsString(newVersion), Map.of("If-Match", "\"0\"")).statusCode());
            var stale = browser.write("POST", base + "/quality-evaluations", json.writeValueAsString(command(asset, rule)), Map.of("Idempotency-Key", UUID.randomUUID().toString()));
            assertEquals(412, stale.statusCode(), stale.body());
            var report = data(browser.get(base + "/quality-evaluations/" + first.get("id") + "/results"));
            assertEquals(version.get("id"), list(report.get("rule_versions")).getFirst().get("id"));
            var altered = new LinkedHashMap<>(command(asset, rule)); altered.put("rule_ids", List.of());
            assertEquals(422, browser.write("POST", base + "/quality-evaluations", json.writeValueAsString(altered), Map.of("Idempotency-Key", key.toString())).statusCode());
        }
    }

    @Test void retencionRetiraElCsvPeroConservaResultadosYPermiteUnaNuevaCarga() throws Exception {
        Context context = context();
        try (var browser = new Browser(account(context, "ANALISTA_CALIDAD"))) {
            String base = base(context); var asset = data(browser.upload(base, CSV));
            var rule = createRule(browser, base, asset, "EMAIL", "VALIDITY", "correo");
            var evaluation = await(browser, base, submit(browser, base, asset, rule, UUID.randomUUID()));
            jdbc.sql("UPDATE m2.csv_inputs SET acquired_at=now()-interval '31 days',expires_at=now()-interval '1 day' WHERE project_id=:p AND id=:id")
                    .param("p", context.project()).param("id", UUID.fromString(asset.get("id").toString())).update();
            csv.expire(context.project(), clock.instant());
            assertTrue(jdbc.sql("SELECT data_ciphertext IS NULL FROM m2.csv_inputs WHERE project_id=:p AND id=:id").param("p", context.project()).param("id", UUID.fromString(asset.get("id").toString())).query(Boolean.class).single());
            assertEquals("EXPIRED", data(browser.get(base + "/quality-evaluations/" + evaluation.get("id"))).get("input_availability"));
            var incident = list(body(browser.get(base + "/quality-incidents")).get("data")).getFirst();
            assertEquals(false, data(browser.get(base + "/quality-incidents/" + incident.get("id") + "/evidence")).get("available"));
            var uploaded = data(browser.upload(base, CSV)); assertNotEquals(asset.get("id"), uploaded.get("id"));
            assertEquals(1, list(data(browser.get(base + "/quality-evaluations/" + evaluation.get("id") + "/results")).get("results")).size());
        }
    }

    @Test void seguimientoExigeRevisionYEliminacionLimpiaIncidenciasConAuditoria() throws Exception {
        Context context = context();
        try (var browser = new Browser(account(context, "ANALISTA_CALIDAD"))) {
            String base = base(context); var asset = data(browser.upload(base, CSV));
            var rule = createRule(browser, base, asset, "EMAIL", "VALIDITY", "correo");
            var evaluation = await(browser, base, submit(browser, base, asset, rule, UUID.randomUUID()));
            var incident = list(body(browser.get(base + "/quality-incidents")).get("data")).getFirst();
            String events = base + "/quality-incidents/" + incident.get("id") + "/events";
            assertEquals(200, browser.write("POST", events, "{\"status\":\"IN_PROGRESS\",\"comment\":\"Se revisa el origen\"}", Map.of("If-Match", "\"0\"")).statusCode());
            assertEquals(412, browser.write("POST", events, "{\"status\":\"RESOLVED\"}", Map.of("If-Match", "\"0\"")).statusCode());
            assertEquals(1, list(body(browser.get(events)).get("data")).size());
            assertEquals(428, browser.write("DELETE", base + "/quality-evaluations/" + evaluation.get("id"), null, Map.of()).statusCode());
            assertEquals(204, browser.write("DELETE", base + "/quality-evaluations/" + evaluation.get("id"), null, Map.of("If-Match", "\"" + evaluation.get("revision") + "\"")).statusCode());
            assertEquals(404, browser.get(base + "/quality-evaluations/" + evaluation.get("id")).statusCode());
            assertTrue(list(body(browser.get(base + "/quality-incidents")).get("data")).isEmpty());
            assertEquals(1L, jdbc.sql("SELECT count(*) FROM m2.audit_events WHERE project_id=:p AND action='evaluation.delete'").param("p", context.project()).query(Long.class).single());
            assertEquals(200, browser.get(base + "/quality-rules/" + rule.get("id")).statusCode());
        }
    }

    @Test void catalogoDePermisosNoConcedeCalidadAlAdministradorYLaEscrituraExigeCsrf() throws Exception {
        assertEquals(7L, jdbc.sql("SELECT count(*) FROM autorizacion.permiso WHERE code LIKE 'm2.%'").query(Long.class).single());
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM autorizacion.rol_permiso rp JOIN autorizacion.rol r ON r.id=rp.role_id JOIN autorizacion.permiso p ON p.id=rp.permission_id WHERE r.code='ADMIN_SISTEMA' AND p.code LIKE 'm2.%'").query(Long.class).single());
        Context context = context();
        try (var browser = new Browser(account(context, "ANALISTA_CALIDAD"))) {
            assertEquals(403, browser.raw("POST", base(context) + "/quality-rules", "{}", Map.of()).statusCode());
            String large = "{\"name\":\"" + "x".repeat(262145) + "\"}";
            assertEquals(413, browser.write("POST", base(context) + "/quality-rules", large, Map.of()).statusCode());
            var chunked = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + base(context) + "/quality-rules"))
                    .header("Content-Type", "application/json").timeout(Duration.ofSeconds(20));
            browser.csrf().forEach(chunked::header);
            var response = browser.client.send(chunked.POST(HttpRequest.BodyPublishers.ofInputStream(() -> new java.io.ByteArrayInputStream(large.getBytes(StandardCharsets.UTF_8)))).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(413, response.statusCode(), response.body());
        }
    }

    @Test void evidenciaDeObligatoriedadNoIncluyeOtrosCamposDeLaMismaRegla() throws Exception {
        Context context = context();
        try (var browser = new Browser(account(context, "ANALISTA_CALIDAD"))) {
            String base = base(context); var input = data(browser.upload(base, CSV));
            var version = Map.of("dimension", "COMPLETENESS", "definition", Map.of("kind", "REQUIRED", "fields", List.of("id", "correo")),
                    "threshold", 100, "minimum_coverage", 100, "critical", false);
            var rule = data(browser.write("POST", base + "/quality-rules", json.writeValueAsString(Map.of("asset_id", input.get("id"), "name", "Campos obligatorios", "version", version)), Map.of()));
            var evaluation = await(browser, base, submit(browser, base, input, rule, UUID.randomUUID()));
            var incident = list(body(browser.get(base + "/quality-incidents?evaluation_id=" + evaluation.get("id"))).get("data")).getFirst();
            var evidence = data(browser.get(base + "/quality-incidents/" + incident.get("id") + "/evidence"));
            assertEquals(java.util.Set.of("correo"), object(evidence.get("values")).keySet());
        }
    }

    @Test void cincoUsuariosPuedenEvaluarUnCsvDeDiezMilFilas() throws Exception {
        Context context = context();
        List<Account> accounts = java.util.stream.IntStream.range(0, 5).mapToObj(index -> account(context, "ANALISTA_CALIDAD")).toList();
        var content = new StringBuilder("id,correo\n");
        for (int index = 0; index < 10000; index++) content.append(index).append(",persona").append(index).append("@example.test\n");
        try (var owner = new Browser(accounts.getFirst()); var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            String base = base(context); var input = data(owner.upload(base, content.toString()));
            var rule = createRule(owner, base, input, "UNIQUE_KEY", "UNIQUENESS", "id");
            List<java.util.concurrent.Future<Map<String, Object>>> jobs = accounts.stream().map(account -> executor.submit(() -> {
                try (var browser = new Browser(account)) { return await(browser, base, submit(browser, base, input, rule, UUID.randomUUID())); }
            })).toList();
            for (var job : jobs) assertEquals("PASS", job.get(45, java.util.concurrent.TimeUnit.SECONDS).get("quality_outcome"));
            assertEquals(5L, jdbc.sql("SELECT count(*) FROM m2.evaluations WHERE project_id=:p AND state='COMPLETED'").param("p", context.project()).query(Long.class).single());
        }
    }

    @Test void unAlcanceDeActivoNoConcedeAccesoGlobalALosCsvDelProyecto() throws Exception {
        Context context = context(); Account scoped = account(context, "ANALISTA_CALIDAD");
        try (var owner = new Browser(account(context, "ANALISTA_CALIDAD")); var browser = new Browser(scoped)) {
            owner.upload(base(context), CSV);
            // Con M1 integrado (V64) el alcance ASSET referencia un activo real del catálogo del proyecto.
            jdbc.sql("UPDATE autorizacion.alcance_asignacion SET resource_scope='ASSET',asset_id=:asset WHERE role_assignment_id=:assignment")
                    .param("asset", activoCatalogo(context, scoped.user())).param("assignment", scoped.assignment()).update();
            assertEquals(403, browser.get(base(context) + "/quality-assets").statusCode());
            assertEquals(403, browser.write("POST", base(context) + "/quality-rules", "{", Map.of()).statusCode());
        }
    }

    @Test void tiposYCardinalidadSeValidanEnCreacionYVersionesPorHttp() throws Exception {
        Context context = context();
        try (var browser = new Browser(account(context, "ANALISTA_CALIDAD"))) {
            String base = base(context);
            var asset = data(browser.upload(base, "id,contacto,edad,fecha\n1,invalido,20,2026-12-02T10:00:00Z\n2,ana@example.test,error,no-es-fecha\n",
                    Map.of("id", "TEXT", "contacto", "EMAIL", "edad", "NUMBER", "fecha", "DATE")));
            for (var invalid : List.of(
                    Map.of("kind", "NUMBER_RANGE", "fields", List.of("contacto"), "minimum", 0, "maximum", 100),
                    Map.of("kind", "EMAIL", "fields", List.of("edad")),
                    Map.of("kind", "EMAIL", "fields", List.of("contacto", "id")),
                    Map.of("kind", "FIELD_EQUALS", "fields", List.of("edad", "id")),
                    Map.of("kind", "WITHIN_AGE", "fields", List.of("contacto"), "max_age_seconds", 10),
                    Map.of("kind", "ALLOWED_VALUES", "fields", List.of("edad"), "allowed_values", List.of("activo")),
                    Map.of("kind", "NUMBER_RANGE", "fields", List.of("edad"), "minimum", 100, "maximum", 0))) {
                String kind = invalid.get("kind").toString();
                String dimension = kind.equals("FIELD_EQUALS") ? "CONSISTENCY" : kind.equals("WITHIN_AGE") ? "TIMELINESS" : "VALIDITY";
                var version = Map.of("dimension", dimension, "definition", invalid, "threshold", 100, "minimum_coverage", 100, "critical", false);
                assertEquals(422, browser.write("POST", base + "/quality-rules", json.writeValueAsString(Map.of("asset_id", asset.get("id"), "name", "Inválida", "version", version)), Map.of()).statusCode());
            }
            var rule = createRule(browser, base, asset, "EMAIL", "VALIDITY", "contacto");
            var badVersion = Map.of("dimension", "VALIDITY", "definition", Map.of("kind", "EMAIL", "fields", List.of("edad")), "minimum_coverage", 100, "critical", false);
            assertEquals(422, browser.write("POST", base + "/quality-rules/" + rule.get("id") + "/versions", json.writeValueAsString(badVersion), Map.of("If-Match", "\"0\"")).statusCode());
            assertEquals(1, list(data(browser.get(base + "/quality-rules/" + rule.get("id"))).get("versions")).size());
            var evaluation = await(browser, base, submit(browser, base, asset, rule, UUID.randomUUID()));
            var results = list(data(browser.get(base + "/quality-evaluations/" + evaluation.get("id") + "/results")).get("results"));
            assertEquals(1, ((Number) results.getFirst().get("numerator")).intValue());
            assertEquals(2, ((Number) results.getFirst().get("denominator")).intValue());
            var rangeVersion = Map.of("dimension", "VALIDITY", "definition", Map.of("kind", "NUMBER_RANGE", "fields", List.of("edad"), "minimum", 0, "maximum", 120), "minimum_coverage", 100, "critical", false);
            var rangeResponse = browser.write("POST", base + "/quality-rules", json.writeValueAsString(Map.of("asset_id", asset.get("id"), "name", "Edad válida", "version", rangeVersion)), Map.of());
            assertEquals(201, rangeResponse.statusCode(), rangeResponse.body());
            var rangeJob = await(browser, base, submit(browser, base, asset, data(rangeResponse), UUID.randomUUID()));
            var rangeResult = list(data(browser.get(base + "/quality-evaluations/" + rangeJob.get("id") + "/results")).get("results")).getFirst();
            assertEquals(1, ((Number) rangeResult.get("numerator")).intValue());
            assertEquals(2, ((Number) rangeResult.get("denominator")).intValue());
        }
    }

    @Test void noPermiteEjecutarUnaReglaAnteriorConTipoIncompatible() throws Exception {
        Context context = context(); Account account = account(context, "ANALISTA_CALIDAD");
        try (var browser = new Browser(account)) {
            String base = base(context);
            var typed = data(browser.upload(base, CSV));
            var valid = createRule(browser, base, typed, "EMAIL", "VALIDITY", "correo");
            var definition = ruleRepository.versions(context.project(), UUID.fromString(valid.get("id").toString()), 0, 1).getFirst().definition();
            var legacyDefinition = new org.dataanaliticsent.Calidad.Dominio.QualityEngine.Rule(UUID.randomUUID(), definition.dimension(), definition.kind(), definition.fields(),
                    definition.threshold(), definition.minimumCoverage(), definition.critical(), definition.blankIsMissing(), definition.minimum(), definition.maximum(),
                    definition.allowedValues(), definition.referenceId(), definition.referenceVersion(), definition.referenceKey(), definition.referenceField(), definition.tolerance(), definition.maxAgeSeconds());
            var oldAsset = data(browser.upload(base, CSV, Map.of("id", "TEXT", "correo", "TEXT", "edad", "TEXT")));
            var legacy = ruleRepository.create(context.project(), UUID.fromString(oldAsset.get("id").toString()), "Regla anterior", legacyDefinition, account.user(), clock.instant());
            var version = ruleRepository.versions(context.project(), legacy.id(), 0, 1).getFirst();
            var command = Map.of("asset_id", oldAsset.get("id"), "metadata_version_id", oldAsset.get("metadata_version_id"), "local_input_id", oldAsset.get("local_input_id"),
                    "rule_ids", List.of(legacy.id().toString()), "expected_rule_versions", Map.of(legacy.id().toString(), version.id().toString()));
            assertEquals(422, browser.write("POST", base + "/quality-evaluations", json.writeValueAsString(command), Map.of("Idempotency-Key", UUID.randomUUID().toString())).statusCode());
            assertTrue(list(body(browser.get(base + "/quality-evaluations")).get("data")).isEmpty());
        }
    }

    @Test void csvLegadoResuelveCorreoYEdadSinCambiarIdentidadNiResultadosAnteriores() throws Exception {
        Context context = context(); Account account = account(context, "ANALISTA_CALIDAD");
        jdbc.sql("UPDATE contexto.proyecto SET name='Calidad heredada QA' WHERE id=:id").param("id", context.project()).update();
        try (var browser = new Browser(account)) {
            String base = base(context);
            String content = "id_cliente,nombre,correo,estado,edad,actualizado\n001,Ana,ana@example.test,activo,20,2026-12-02T10:00:00Z\n002,Luis,invalido,inactivo,veinte,no-es-fecha\n";
            var allText = Map.of("id_cliente", "TEXT", "nombre", "TEXT", "correo", "TEXT", "estado", "TEXT", "edad", "TEXT", "actualizado", "TEXT");
            var asset = data(browser.upload(base, content, allText));
            var required = createRule(browser, base, asset, "REQUIRED", "COMPLETENESS", "nombre");
            var oldJob = await(browser, base, submit(browser, base, asset, required, UUID.randomUUID()));
            var comparisonVersion = Map.of("dimension", "CONSISTENCY", "definition", Map.of("kind", "FIELD_EQUALS", "fields", List.of("edad", "estado")), "minimum_coverage", 100, "critical", false);
            var comparisonResponse = browser.write("POST", base + "/quality-rules", json.writeValueAsString(Map.of("asset_id", asset.get("id"), "name", "Comparación original de texto", "version", comparisonVersion)), Map.of());
            assertEquals(201, comparisonResponse.statusCode(), comparisonResponse.body());
            var oldComparison = await(browser, base, submit(browser, base, asset, data(comparisonResponse), UUID.randomUUID()));
            UUID id = UUID.fromString(asset.get("id").toString());
            String encrypted = jdbc.sql("SELECT data_ciphertext FROM m2.csv_inputs WHERE project_id=:p AND id=:id").param("p", context.project()).param("id", id).query(String.class).single();
            // Simula las filas anteriores a V62, que no registraban la confirmación ni el perfil de ejecución.
            jdbc.sql("UPDATE m2.csv_inputs SET types_confirmed=false,name='Legado UI QA' WHERE project_id=:p AND id=:id").param("p", context.project()).param("id", id).update();
            jdbc.sql("UPDATE m2.evaluations SET input_profiles='{}'::jsonb WHERE project_id=:p AND id=:id").param("p", context.project()).param("id", UUID.fromString(oldJob.get("id").toString())).update();
            var metadata = data(browser.get(base + "/assets/" + id + "/input"));
            assertEquals(asset.get("metadata_version_id"), metadata.get("metadata_version_id"));
            var scope = object(metadata.get("scope"));
            assertEquals(allText, object(scope.get("column_types")));
            assertEquals(Map.of("id_cliente", "TEXT", "nombre", "TEXT", "correo", "EMAIL", "estado", "TEXT", "edad", "NUMBER", "actualizado", "DATE"), object(scope.get("rule_column_types")));
            var email = createRule(browser, base, asset, "EMAIL", "VALIDITY", "correo");
            var job = await(browser, base, submit(browser, base, asset, email, UUID.randomUUID()));
            assertEquals("EMAIL", object(object(job.get("scope")).get("rule_column_types")).get("correo"));
            var historical = data(browser.get(base + "/quality-evaluations/" + oldJob.get("id") + "/results"));
            assertEquals(allText, object(object(object(historical.get("evaluation")).get("scope")).get("rule_column_types")));
            assertEquals(2, ((Number) list(historical.get("results")).getFirst().get("numerator")).intValue());
            var oldIncident = list(body(browser.get(base + "/quality-incidents?evaluation_id=" + oldComparison.get("id"))).get("data")).stream().filter(row -> "2".equals(row.get("record_reference"))).findFirst().orElseThrow();
            var oldEvidence = data(browser.get(base + "/quality-incidents/" + oldIncident.get("id") + "/evidence"));
            assertEquals("20", object(oldEvidence.get("values")).get("edad"));
            assertEquals(encrypted, jdbc.sql("SELECT data_ciphertext FROM m2.csv_inputs WHERE project_id=:p AND id=:id").param("p", context.project()).param("id", id).query(String.class).single());
            assertEquals(1, list(body(browser.get(base + "/quality-assets")).get("data")).size());
            assertTrue(csv.input(context.project(), id).rows().getFirst().get("edad") instanceof java.math.BigDecimal);
            assertEquals("veinte", csv.input(context.project(), id).rows().getLast().get("edad"));
            assertEquals("001", csv.input(context.project(), id).rows().getFirst().get("id_cliente"));
            try (var reader = new Browser(account(context, "ANALISTA_NEGOCIO"))) {
                var response = reader.get(base + "/assets/" + id + "/input");
                assertEquals(200, response.statusCode()); assertFalse(response.body().contains("ana@example.test"));
            }
        }
    }

    private UUID activoCatalogo(Context context, UUID actor) {
        UUID source = UUID.randomUUID(), asset = UUID.randomUUID(), version = UUID.randomUUID();
        jdbc.sql("""
                WITH f AS (
                    INSERT INTO catalogo.fuente(id,project_id,name,type,status,connection_configuration,created_by,created_at,updated_at)
                    VALUES(:source,:project,'Origen M1','csv','enabled','{}'::jsonb,:actor,now(),now())),
                v AS (
                    INSERT INTO versionado.version_recurso(id,project_id,resource_type,resource_id,number,created_at,actor_type,actor_id,
                        reason,representation_version,state_payload,content_hash)
                    VALUES(:version,:project,'catalogo.activo',:asset,1,now(),'USER',:actor,'Fixture M2',1,'{}'::jsonb,repeat('0',64)))
                INSERT INTO catalogo.activo(id,project_id,source_id,name,kind,origin_object_path,status,structure_origin,
                    current_metadata_version_id,last_discovery_at,updated_at)
                VALUES(:asset,:project,:source,'clientes','csv_dataset','clientes.csv','active','inferred',:version,now(),now())
                """).param("source", source).param("project", context.project()).param("actor", actor)
                .param("version", version).param("asset", asset).update();
        return asset;
    }

    @Test void b3RealConLecturasPermisosIncidenciasYRetencionDelRecibo() throws Exception {
        var context = context(); var analyst = account(context, "ANALISTA_CALIDAD"); var owner = account(context, "GESTOR_CATALOGO"); var admin = platformAdmin(context);
        try (var metadata = new MetadataPermissions(); var browser = new Browser(analyst); var catalog = new Browser(owner); var root = new Browser(admin)) {
            String base = base(context);
            for (boolean defects : List.of(false, true)) {
                var asset = catalogDataset(catalog, context, B3Fixture.csv(defects));
                var ruleList = b3Rules(browser, base, asset);
                var command = liveCommand(asset, ruleList);
                // El rol de Calidad y el acceso M1 no sustituyen una concesión de contenido TC13.
                var denied = browser.write("POST", base + "/quality-evaluations", json.writeValueAsString(command), Map.of("Idempotency-Key", UUID.randomUUID().toString()));
                assertEquals(403, denied.statusCode(), denied.body());
                String grants = "/api/v1/organizations/" + context.org() + "/projects/" + context.project() + "/content-grants";
                var granted = root.write("POST", grants, json.writeValueAsString(Map.of("assignment_id", analyst.assignment(), "resource_scope", "ASSET", "resource_id", asset.get("id"),
                        "permissions", List.of("tc13.reads.create", "tc13.content.read", "tc13.reads.receipts.read"), "reason", "Prueba conjunta B3 M2")), Map.of());
                assertEquals(201, granted.statusCode(), granted.body());
                UUID key = UUID.randomUUID();
                var response = browser.write("POST", base + "/quality-evaluations", json.writeValueAsString(command), Map.of("Idempotency-Key", key.toString()));
                assertEquals(202, response.statusCode(), response.body()); var evaluation = data(response);
                assertEquals("COMPLETED", evaluation.get("state")); assertEquals(defects ? "FAIL" : "PASS", evaluation.get("quality_outcome"));
                assertEquals("TC13_ROW_NUMBER", evaluation.get("row_reference_kind")); assertNotNull(evaluation.get("read_id"));
                var receipt = browser.get(base + "/reads/" + evaluation.get("read_id")); assertEquals(200, receipt.statusCode(), receipt.body());
                assertEquals(evaluation.get("read_id"), data(receipt).get("read_id"));
                var replay = browser.write("POST", base + "/quality-evaluations", json.writeValueAsString(command), Map.of("Idempotency-Key", key.toString()));
                assertEquals(202, replay.statusCode(), replay.body()); assertEquals(evaluation.get("id"), data(replay).get("id"));
                assertEquals(1L, jdbc.sql("SELECT count(*) FROM lectura.recibo WHERE project_id=:p AND asset_id=:a").param("p", context.project()).param("a", UUID.fromString(asset.get("id").toString())).query(Long.class).single());
                var report = data(browser.get(base + "/quality-evaluations/" + evaluation.get("id") + "/results"));
                var results = list(report.get("results")); assertEquals(3, results.size());
                assertEquals(0, new java.math.BigDecimal(defects ? "90" : "100").compareTo(new java.math.BigDecimal(results.getFirst().get("metric_value").toString())));
                assertEquals(defects ? "PARTIAL_COVERAGE" : "PASS", results.get(1).get("compliance_state"));
                var findingsResponse = browser.get(base + "/quality-incidents?evaluation_id=" + evaluation.get("id"));
                assertEquals(200, findingsResponse.statusCode(), findingsResponse.body()); var findings = list(body(findingsResponse).get("data"));
                assertEquals(defects ? 7 : 0, findings.size()); assertFalse(findingsResponse.body().contains("cliente1@example.com"));
                if (defects) {
                    assertTrue(findings.stream().anyMatch(f -> "4".equals(f.get("record_reference")) && "MISSING_VALUE".equals(f.get("problem_code"))));
                    var evidence = browser.get(base + "/quality-incidents/" + findings.getFirst().get("id") + "/evidence");
                    assertEquals(200, evidence.statusCode()); assertEquals(false, data(evidence).get("available")); assertEquals(evaluation.get("read_id"), data(evidence).get("read_id"));
                }
                var partial = new LinkedHashMap<>(command); partial.put("max_rows", 10);
                var partialResponse = browser.write("POST", base + "/quality-evaluations", json.writeValueAsString(partial), Map.of("Idempotency-Key", UUID.randomUUID().toString()));
                assertEquals(422, partialResponse.statusCode(), partialResponse.body()); assertTrue(partialResponse.body().contains("INPUT_PARTIAL"));
                assertEquals(0L, jdbc.sql("SELECT count(*) FROM m2.incidents i JOIN m2.evaluations e ON e.id=i.evaluation_id AND e.project_id=i.project_id WHERE e.project_id=:p AND e.failure_code='INPUT_PARTIAL'").param("p", context.project()).query(Long.class).single());
                var overview = browser.get(base + "/assets/" + asset.get("id") + "/quality-overview"); assertEquals(200, overview.statusCode(), overview.body());
                assertEquals(3, object(data(overview).get("dimension_evaluations")).size());
                var removed = browser.write("DELETE", base + "/quality-evaluations/" + evaluation.get("id"), null, Map.of("If-Match", "\"" + evaluation.get("revision") + "\""));
                assertEquals(204, removed.statusCode(), removed.body()); assertEquals(200, browser.get(base + "/reads/" + evaluation.get("read_id")).statusCode());
                var revocation = root.write("POST", grants + "/" + list(body(granted).get("data")).getFirst().get("id") + "/revocations", "{\"reason\":\"Fin de concesion B3\"}", Map.of());
                assertEquals(204, revocation.statusCode(), revocation.body());
                assertEquals(403, browser.write("POST", base + "/quality-evaluations", json.writeValueAsString(command), Map.of("Idempotency-Key", UUID.randomUUID().toString())).statusCode());
            }
            assertEquals(0L, jdbc.sql("SELECT count(*) FROM m2.csv_inputs WHERE project_id=:p").param("p", context.project()).query(Long.class).single());
        }
    }

    /** Simula la delegacion de metadatos pendiente de acuerdo con M1, solo en esta prueba aislada. */
    private class MetadataPermissions implements AutoCloseable {
        private final List<UUID> inserted;
        MetadataPermissions() {
            inserted = jdbc.sql("""
                    INSERT INTO autorizacion.rol_permiso(role_id,permission_id)
                    SELECT r.id,p.id FROM autorizacion.rol r CROSS JOIN autorizacion.permiso p
                    WHERE r.code='ANALISTA_CALIDAD' AND p.code IN ('m1.assets.read','m1.dictionary.read')
                    ON CONFLICT DO NOTHING RETURNING permission_id
                    """).query(UUID.class).list();
        }
        public void close() {
            for (UUID permission : inserted) jdbc.sql("DELETE FROM autorizacion.rol_permiso WHERE role_id=(SELECT id FROM autorizacion.rol WHERE code='ANALISTA_CALIDAD') AND permission_id=:id").param("id", permission).update();
        }
    }

    @Test void calidadNoAmpliaLaMatrizDeM1YExplicaLaDependenciaDeMetadatos() throws Exception {
        var context = context(); var analyst = account(context, "ANALISTA_CALIDAD"); var owner = account(context, "GESTOR_CATALOGO");
        try (var catalog = new Browser(owner); var browser = new Browser(analyst)) {
            var asset = catalogDataset(catalog, context, B3Fixture.csv(false));
            var response = browser.get(base(context) + "/assets/" + asset.get("id") + "/input");
            assertEquals(403, response.statusCode(), response.body()); assertTrue(response.body().contains("CATALOG_METADATA_ACCESS_REQUIRED"));
            assertEquals(0L, jdbc.sql("SELECT count(*) FROM lectura.recibo WHERE project_id=:p").param("p", context.project()).query(Long.class).single());
        }
    }

    private Account platformAdmin(Context context) {
        var admin = account(context, "ADMIN_SISTEMA");
        jdbc.sql("INSERT INTO autorizacion.asignacion_rol(id,user_id,role_id,scope_type,assigned_by) SELECT :id,:u,id,'PLATFORM',:u FROM autorizacion.rol WHERE code='ADMIN_SISTEMA'").param("id", UUID.randomUUID()).param("u", admin.user()).update();
        return admin;
    }
    private Map<String, Object> catalogDataset(Browser browser, Context context, String content) throws Exception {
        String base = base(context);
        var uploaded = browser.write("POST", base + "/csv-files", content, Map.of("Content-Type", "text/csv; charset=utf-8")); assertEquals(201, uploaded.statusCode(), uploaded.body());
        var registered = browser.write("POST", base + "/sources", json.writeValueAsString(Map.of("name", "B3 derivado", "type", "csv", "reason", "Prueba M2", "configuration", Map.of("file_ref", data(uploaded).get("id"), "encoding", "utf-8", "delimiter", ","))), Map.of());
        assertEquals(201, registered.statusCode(), registered.body()); String source = data(registered).get("id").toString();
        var activated = browser.write("POST", base + "/sources/" + source + "/activations", "{\"expected_revision\":0,\"reason\":\"Prueba B3\"}", Map.of()); assertEquals(200, activated.statusCode(), activated.body());
        var discovered = browser.write("POST", base + "/sources/" + source + "/csv-discoveries", "{\"expected_revision\":1}", Map.of()); assertEquals(201, discovered.statusCode(), discovered.body());
        return Map.of("id", data(discovered).get("asset_id"), "metadata_version_id", data(discovered).get("metadata_version_id"));
    }
    private List<Map<String, Object>> b3Rules(Browser browser, String base, Map<String, Object> asset) throws Exception {
        var result = new java.util.ArrayList<Map<String, Object>>();
        try (var stream = getClass().getResourceAsStream("/calidad/oraculo_b3.json")) {
            var oracle = json.readValue(stream, new TypeReference<Map<String, Object>>() { });
            for (var entry : list(oracle.get("rules"))) {
                var definition = new LinkedHashMap<String, Object>(); definition.put("kind", entry.get("kind")); definition.put("fields", entry.get("fields"));
                for (String field : List.of("blank_is_missing", "minimum", "maximum")) if (entry.containsKey(field)) definition.put(field, entry.get(field));
                var version = Map.of("dimension", entry.get("dimension"), "definition", definition, "threshold", entry.get("threshold"), "minimum_coverage", entry.get("minimum_coverage"), "critical", false);
                var response = browser.write("POST", base + "/quality-rules", json.writeValueAsString(Map.of("asset_id", asset.get("id"), "name", "B3 " + entry.get("kind"), "version", version)), Map.of());
                assertEquals(201, response.statusCode(), response.body()); result.add(data(response));
            }
        }
        return result;
    }
    private Map<String, Object> liveCommand(Map<String, Object> asset, List<Map<String, Object>> rules) {
        var versions = new LinkedHashMap<String, Object>(); rules.forEach(rule -> versions.put(rule.get("id").toString(), object(rule.get("current_version")).get("id")));
        return Map.of("input_kind", "TC13_LIVE", "asset_id", asset.get("id"), "metadata_version_id", asset.get("metadata_version_id"), "rule_ids", rules.stream().map(rule -> rule.get("id")).toList(), "expected_rule_versions", versions);
    }

    private Context context() {
        UUID org = UUID.randomUUID(), project = UUID.randomUUID();
        jdbc.sql("INSERT INTO contexto.organizacion(id,name) VALUES(:id,'Empresa QA M2')").param("id", org).update();
        jdbc.sql("INSERT INTO contexto.proyecto(id,organization_id,name) VALUES(:id,:org,'Calidad QA')").param("id", project).param("org", org).update();
        return new Context(org, project);
    }
    private Account account(Context context, String role) {
        UUID user = UUID.randomUUID(), orgMember = UUID.randomUUID(), projectMember = UUID.randomUUID(), assignment = UUID.randomUUID();
        String email = user + "@example.test";
        jdbc.sql("INSERT INTO identidad.usuario(id,email,display_name) VALUES(:id,:email,'Prueba Calidad')").param("id", user).param("email", email).update();
        jdbc.sql("INSERT INTO identidad.credencial_local(user_id,password_hash) VALUES(:id,:hash)").param("id", user).param("hash", encoder.encode(PASSWORD)).update();
        jdbc.sql("INSERT INTO contexto.membresia_organizacion(id,user_id,organization_id,assigned_by) VALUES(:id,:user,:org,:user)").param("id", orgMember).param("user", user).param("org", context.org()).update();
        jdbc.sql("INSERT INTO contexto.membresia_proyecto(id,organization_membership_id,user_id,organization_id,project_id,assigned_by) VALUES(:id,:member,:user,:org,:project,:user)")
                .param("id", projectMember).param("member", orgMember).param("user", user).param("org", context.org()).param("project", context.project()).update();
        jdbc.sql("INSERT INTO autorizacion.asignacion_rol(id,user_id,role_id,scope_type,project_membership_id,project_id,assigned_by) SELECT :id,:user,id,'PROJECT',:member,:project,:user FROM autorizacion.rol WHERE code=:role")
                .param("id", assignment).param("user", user).param("member", projectMember).param("project", context.project()).param("role", role).update();
        jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id,role_assignment_id,project_id,resource_scope) VALUES(:id,:assignment,:project,'PROJECT')").param("id", UUID.randomUUID()).param("assignment", assignment).param("project", context.project()).update();
        return new Account(user, assignment, email);
    }
    private String base(Context context) { return "/api/v1/projects/" + context.project(); }
    private Map<String, Object> createRule(Browser browser, String base, Map<String, Object> asset, String kind, String dimension, String field) throws Exception {
        var version = Map.of("dimension", dimension, "definition", Map.of("kind", kind, "fields", List.of(field)), "threshold", 100, "minimum_coverage", 100, "critical", false);
        var response = browser.write("POST", base + "/quality-rules", json.writeValueAsString(Map.of("asset_id", asset.get("id"), "name", "Regla " + kind, "version", version)), Map.of());
        assertEquals(201, response.statusCode(), response.body()); return data(response);
    }
    private Map<String, Object> command(Map<String, Object> asset, Map<String, Object> rule) {
        return Map.of("asset_id", asset.get("id"), "metadata_version_id", asset.get("metadata_version_id"), "local_input_id", asset.get("local_input_id"),
                "rule_ids", List.of(rule.get("id")), "expected_rule_versions", Map.of(rule.get("id").toString(), object(rule.get("current_version")).get("id")));
    }
    private Map<String, Object> submit(Browser browser, String base, Map<String, Object> asset, Map<String, Object> rule, UUID key) throws Exception {
        var response = browser.write("POST", base + "/quality-evaluations", json.writeValueAsString(command(asset, rule)), Map.of("Idempotency-Key", key.toString()));
        assertEquals(202, response.statusCode(), response.body()); return data(response);
    }
    private Map<String, Object> await(Browser browser, String base, Map<String, Object> evaluation) throws Exception {
        for (int attempt = 0; attempt < 400; attempt++) {
            var current = data(browser.get(base + "/quality-evaluations/" + evaluation.get("id")));
            if (List.of("COMPLETED", "FAILED").contains(current.get("state"))) { assertEquals("COMPLETED", current.get("state"), current.toString()); return current; }
            Thread.sleep(25);
        }
        throw new AssertionError("La evaluación no terminó en diez segundos.");
    }
    private Map<String, Object> body(HttpResponse<String> response) { return json.readValue(response.body(), new TypeReference<>() {}); }
    private Map<String, Object> data(HttpResponse<String> response) { return object(body(response).get("data")); }
    @SuppressWarnings("unchecked") private Map<String, Object> object(Object value) { return (Map<String, Object>) value; }
    @SuppressWarnings("unchecked") private List<Map<String, Object>> list(Object value) { return (List<Map<String, Object>>) value; }
    private class Browser implements AutoCloseable {
        final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).connectTimeout(Duration.ofSeconds(5)).build();
        Browser(Account account) throws Exception {
            String form = "email=" + URLEncoder.encode(account.email(), StandardCharsets.UTF_8) + "&password=" + URLEncoder.encode(PASSWORD, StandardCharsets.UTF_8);
            var headers = new LinkedHashMap<>(csrf()); headers.put("Content-Type", "application/x-www-form-urlencoded");
            var response = raw("POST", "/api/v1/auth/login", form, headers); assertEquals(200, response.statusCode(), response.body());
        }
        HttpResponse<String> raw(String method, String path, String content, Map<String, String> headers) throws Exception {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(20));
            if (content != null && !headers.containsKey("Content-Type")) request.header("Content-Type", "application/json");
            headers.forEach(request::header);
            return client.send(request.method(method, content == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(content)).build(), HttpResponse.BodyHandlers.ofString());
        }
        HttpResponse<String> get(String path) throws Exception { return raw("GET", path, null, Map.of()); }
        Map<String, String> csrf() throws Exception { var token = data(get("/api/v1/auth/csrf")); return Map.of(token.get("header_name").toString(), token.get("token").toString()); }
        HttpResponse<String> write(String method, String path, String content, Map<String, String> extra) throws Exception {
            var headers = new LinkedHashMap<>(csrf()); headers.putAll(extra); return raw(method, path, content, headers);
        }
        HttpResponse<String> upload(String base, String content) throws Exception {
            return upload(base, content, Map.of());
        }
        HttpResponse<String> upload(String base, String content, Map<String, String> types) throws Exception {
            String boundary = "qa" + UUID.randomUUID();
            String payload = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"clientes.csv\"\r\nContent-Type: text/csv\r\n\r\n" + content
                    + "\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"column_types\"\r\n\r\n" + json.writeValueAsString(types) + "\r\n--" + boundary + "--\r\n";
            var response = write("POST", base + "/csv-inputs", payload, Map.of("Content-Type", "multipart/form-data; boundary=" + boundary));
            assertTrue(List.of(200, 201).contains(response.statusCode()), response.body()); return response;
        }
        @Override public void close() { client.close(); }
    }
}
