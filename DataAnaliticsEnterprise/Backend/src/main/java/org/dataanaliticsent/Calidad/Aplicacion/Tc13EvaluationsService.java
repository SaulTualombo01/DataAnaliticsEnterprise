package org.dataanaliticsent.Calidad.Aplicacion;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.dataanaliticsent.Calidad.Dominio.FieldCompatibility;
import org.dataanaliticsent.Calidad.Dominio.QualityEngine;
import org.dataanaliticsent.Calidad.Infraestructura.QualityStore;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi;
import org.dataanaliticsent.TroncoComun.autorizacion.AutorizacionApi;
import org.dataanaliticsent.TroncoComun.autorizacion.SolicitudAcceso;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.dataanaliticsent.Calidad.Aplicacion.QualityRulesService.*;

/** Ejecuta live en el hilo autenticado: no propaga sesiones a workers ni almacena celdas. */
@Service
public class Tc13EvaluationsService {
    private final ObjectProvider<LecturasApi> readers;
    private final QualityInputCatalog inputs;
    private final CsvQualityService access;
    private final QualityRulesService rules;
    private final QualityStore store;
    private final QualityReportWriter publisher;
    private final QualityEvaluationsService evaluations;
    private final Clock clock;
    private final AutorizacionApi authorization;
    private final TransactionTemplate tx;
    private final Semaphore concurrent = new Semaphore(2);
    private final Tc13InputAdapter adapter = new Tc13InputAdapter();
    private record Job(UUID id, QualityInputCatalog.Profile profile, List<QualityEngine.Rule> definitions,
                       List<Map<String, Object>> versions, boolean replay) { }

    public Tc13EvaluationsService(ObjectProvider<LecturasApi> readers, QualityInputCatalog inputs, CsvQualityService access,
            QualityRulesService rules, QualityStore store, QualityReportWriter publisher,
            QualityEvaluationsService evaluations, Clock clock, PlatformTransactionManager transactions, AutorizacionApi authorization) {
        this.readers = readers; this.inputs = inputs; this.access = access; this.rules = rules; this.store = store;
        this.publisher = publisher; this.evaluations = evaluations; this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
        this.authorization = authorization;
    }

    public Map<String, Object> submit(UUID actor, UUID project, UUID key, Map<String, Object> body) {
        access.authorize(actor, project, "m2.evaluations.execute");
        keys(body, "input_kind", "asset_id", "metadata_version_id", "rule_ids", "expected_rule_versions", "max_rows", "max_bytes", "timeout_ms");
        if (!"TC13_LIVE".equals(body.get("input_kind"))) throw new IllegalArgumentException("Selecciona TC13_LIVE.");
        var ids = strings(body.get("rule_ids"));
        if (ids.isEmpty() || ids.size() > 20 || new HashSet<>(ids).size() != ids.size()) throw new IllegalArgumentException("Selecciona entre 1 y 20 reglas únicas.");
        var expected = object(body.get("expected_rule_versions"));
        if (!expected.keySet().equals(Set.copyOf(ids))) throw QualityProblem.conflict();
        UUID asset = uuid(body.get("asset_id")), version = uuid(body.get("metadata_version_id"));
        int maxRows = limit(body, "max_rows", 10000), maxBytes = limit(body, "max_bytes", 10485760), timeout = limit(body, "timeout_ms", 60000);
        var canonical = new TreeMap<>(body); canonical.put("expected_rule_versions", new TreeMap<>(expected));
        String hash = CsvQualityService.hash(store.json(canonical).getBytes(StandardCharsets.UTF_8));
        if (!concurrent.tryAcquire()) throw new QualityProblem(429, "QUEUE_FULL", "Hay dos evaluaciones live en curso. Intenta nuevamente.");
        try {
            var job = tx.execute(status -> reserve(actor, project, asset, version, key, hash, ids, expected));
            if (job.replay()) return replay(actor, project, job.id());
            try {
                var reader = readers.getIfAvailable();
                if (reader == null) throw new QualityProblem(503, "TC13_UNAVAILABLE", "Las lecturas TC13 no están habilitadas.");
                var result = reader.leer(project, new LecturasApi.Solicitud(asset, version, List.copyOf(job.profile().fields().keySet()), "live", maxRows, maxBytes, timeout));
                QualityEngine.Input input;
                try { input = adapter.adapt(job.profile(), result); }
                catch (QualityProblem problem) {
                    if ("INPUT_PARTIAL".equals(problem.code())) saveReceipt(project, job, result.read());
                    throw problem;
                }
                saveReceipt(project, job, result.read());
                var report = new QualityEngine().evaluate(input, job.definitions(), result.read().observed_at(), Duration.ofSeconds(20));
                tx.executeWithoutResult(status -> {
                    access.authorize(actor, project, "m2.evaluations.execute");
                    for (String permission : List.of("tc13.reads.create", "tc13.content.read"))
                        authorization.exigir(actor, SolicitudAcceso.recurso(permission, project, SolicitudAcceso.TipoRecurso.ASSET, asset));
                    publisher.complete(project, actor, asset, job.id(), job.definitions(), job.versions(), report);
                });
                return evaluations.detail(actor, project, job.id());
            } catch (RuntimeException failure) {
                String code = failure instanceof QualityProblem problem ? problem.code() : "EVALUATION_UNAVAILABLE";
                store.execute("UPDATE m2.evaluations SET state='FAILED',failure_code=:code,finished_at=:at,revision=revision+1 WHERE project_id=:project AND id=:id AND state='RUNNING'",
                        Map.of("project", project, "id", job.id(), "code", code, "at", clock.instant()));
                throw failure;
            }
        } finally { concurrent.release(); }
    }

    private Job reserve(UUID actor, UUID project, UUID asset, UUID version, UUID key, String hash, List<String> ids, Map<String, Object> expected) {
        store.select("SELECT pg_advisory_xact_lock(hashtextextended(:project,62))", Map.of("project", project.toString()));
        var rows = store.select("SELECT * FROM m2.evaluations WHERE project_id=:project AND actor_id=:actor AND idempotency_key=:key", Map.of("project", project, "actor", actor, "key", key));
        if (!rows.isEmpty()) {
            if (!hash.equals(rows.getFirst().get("request_hash"))) throw new QualityProblem(409, "IDEMPOTENCY_CONFLICT", "Esa clave ya se utilizó con otra solicitud.");
            return new Job((UUID) rows.getFirst().get("id"), null, List.of(), List.of(), true);
        }
        var pending = store.select("SELECT count(*) AS total FROM m2.evaluations WHERE project_id=:project AND state IN ('QUEUED','RUNNING')", Map.of("project", project));
        if (((Number) pending.getFirst().get("total")).longValue() >= 10) throw new QualityProblem(429, "QUEUE_FULL", "Hay diez evaluaciones pendientes.");
        var profile = inputs.profile(project, asset, version);
        store.select("SELECT id FROM m2.quality_rules WHERE project_id=:project AND id IN (:ids) ORDER BY id FOR SHARE", Map.of("project", project, "ids", ids.stream().map(UUID::fromString).toList()));
        var definitions = new ArrayList<QualityEngine.Rule>(); var versions = new ArrayList<Map<String, Object>>();
        for (String id : ids) {
            var rule = rules.require(project, uuid(id)); var current = rules.current(rule);
            if (!rule.enabled() || !asset.equals(rule.assetId()) || !current.id().equals(uuid(expected.get(id)))) throw QualityProblem.conflict();
            var definition = current.definition();
            if (Set.of(QualityEngine.Kind.FOREIGN_KEY, QualityEngine.Kind.REFERENCE_EQUALS).contains(definition.kind()))
                throw new QualityProblem(422, "TC13_RULE_UNSUPPORTED", "Las reglas live con referencias requieren un contrato adicional de lectura de referencias.");
            FieldCompatibility.validate(definition.kind(), definition.fields(), profile.types());
            if (!profile.types().keySet().containsAll(definition.fields())) throw QualityProblem.conflict();
            definitions.add(definition); var view = rules.versionView(current); view.put("rule_name", rule.name()); versions.add(view);
        }
        UUID id = UUID.randomUUID();
        var params = new LinkedHashMap<String, Object>();
        params.put("project", project); params.put("asset", asset); params.put("actor", actor); params.put("key", key); params.put("hash", hash);
        params.put("id", id); params.put("at", clock.instant()); params.put("origin", store.json(profile.metadata()));
        params.put("definitions", store.json(definitions)); params.put("versions", store.json(versions));
        params.put("profiles", store.json(Map.of(asset.toString(), profile.types())));
        store.execute("""
                INSERT INTO m2.evaluations(id,project_id,asset_id,actor_id,idempotency_key,request_hash,selected_versions,rule_versions,state,submitted_at,started_at,input_profiles,origin)
                VALUES(:id,:project,:asset,:actor,:key,:hash,CAST(:definitions AS jsonb),CAST(:versions AS jsonb),'RUNNING',:at,:at,CAST(:profiles AS jsonb),CAST(:origin AS jsonb))
                """, params);
        store.audit(project, actor, "evaluation.submit", id, clock.instant());
        return new Job(id, profile, List.copyOf(definitions), List.copyOf(versions), false);
    }

    private void saveReceipt(UUID project, Job job, LecturasApi.Recibo read) {
        var origin = new LinkedHashMap<>(job.profile().metadata());
        origin.put("read_id", read.read_id()); origin.put("input_complete", read.scope().complete());
        origin.put("input_acquired_at", read.observed_at()); origin.put("input_row_count", read.counts().returned_rows());
        origin.put("input_byte_count", read.counts().serialized_bytes()); origin.put("row_reference_kind", "TC13_ROW_NUMBER");
        origin.put("receipt", read);
        int changed = store.execute("UPDATE m2.evaluations SET origin=CAST(:origin AS jsonb),read_id=:read WHERE project_id=:project AND id=:id AND state='RUNNING'",
                Map.of("origin", store.json(origin), "read", read.read_id(), "project", project, "id", job.id()));
        if (changed != 1) throw QualityProblem.conflict();
    }
    private Map<String, Object> replay(UUID actor, UUID project, UUID id) {
        var row = evaluations.require(project, id);
        if ("FAILED".equals(row.get("state"))) throw new QualityProblem(422, row.get("failure_code").toString(), "La evaluación anterior falló. Consulta el historial antes de reintentar con otra clave.");
        return evaluations.detail(actor, project, id);
    }
    private int limit(Map<String, Object> body, String field, int maximum) {
        int value;
        if (body.containsKey(field) && !(body.get(field) instanceof Number)) throw new IllegalArgumentException("El límite debe ser un número entero.");
        try { value = decimal(body.getOrDefault(field, field.equals("timeout_ms") ? 20000 : maximum)).intValueExact(); }
        catch (ArithmeticException | NumberFormatException invalid) { throw new IllegalArgumentException("Límite no válido."); }
        if (value < (field.equals("max_bytes") ? 2 : 1) || value > maximum) throw new IllegalArgumentException("Límite fuera del rango permitido.");
        return value;
    }
}
