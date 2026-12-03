package org.dataanaliticsent.Calidad.Aplicacion;

import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.dataanaliticsent.Calidad.Dominio.QualityEngine;
import org.dataanaliticsent.Calidad.Dominio.FieldCompatibility;
import org.dataanaliticsent.Calidad.Infraestructura.QualityStore;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import static org.dataanaliticsent.Calidad.Aplicacion.QualityRulesService.*;

@Service
public class QualityEvaluationsService {
    private final QualityStore store;
    private final CsvQualityService csv;
    private final QualityRulesService rules;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final boolean maintenanceEnabled;
    private final QualityEngine engine = new QualityEngine();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(8));
    private final Set<UUID> dispatched = ConcurrentHashMap.newKeySet();

    public QualityEvaluationsService(QualityStore store, CsvQualityService csv, QualityRulesService rules,
                                      Clock clock, PlatformTransactionManager transactions,
                                      @Value("${m2.worker.enabled:true}") boolean maintenanceEnabled) {
        this.store = store; this.csv = csv; this.rules = rules; this.clock = clock;
        tx = new TransactionTemplate(transactions);
        this.maintenanceEnabled = maintenanceEnabled;
    }

    public Map<String, Object> submit(UUID actor, UUID project, UUID key, Map<String, Object> body) {
        csv.authorize(actor, project, "m2.evaluations.execute");
        keys(body, "asset_id", "metadata_version_id", "local_input_id", "rule_ids", "expected_rule_versions");
        UUID asset = uuid(body.get("asset_id"));
        var input = csv.require(project, asset);
        if (!input.get("metadata_version_id").equals(uuid(body.get("metadata_version_id")))
                || body.containsKey("local_input_id") && !input.get("input_ref_id").equals(uuid(body.get("local_input_id")))) throw QualityProblem.conflict();
        var ids = strings(body.get("rule_ids"));
        if (ids.isEmpty() || ids.size() > 20 || new LinkedHashSet<>(ids).size() != ids.size()) throw new IllegalArgumentException("Selecciona entre 1 y 20 reglas únicas.");
        var expected = object(body.get("expected_rule_versions"));
        if (!expected.keySet().equals(Set.copyOf(ids))) throw QualityProblem.conflict();
        var canonical = new java.util.TreeMap<>(body);
        canonical.put("expected_rule_versions", new java.util.TreeMap<>(expected));
        String hash = CsvQualityService.hash(store.json(canonical).getBytes(StandardCharsets.UTF_8));
        UUID id = tx.execute(status -> {
            store.select("SELECT pg_advisory_xact_lock(hashtextextended(:project,62))", Map.of("project", project.toString()));
            var replay = store.select("SELECT * FROM m2.evaluations WHERE project_id=:project AND actor_id=:actor AND idempotency_key=:key",
                    Map.of("project", project, "actor", actor, "key", key));
            if (!replay.isEmpty()) {
                if (!hash.equals(replay.getFirst().get("request_hash"))) throw new QualityProblem(409, "IDEMPOTENCY_CONFLICT", "Esa clave ya se utilizó con otra solicitud.");
                return (UUID) replay.getFirst().get("id");
            }
            if (!csv.available(input)) throw new QualityProblem(410, "INPUT_EXPIRED", "El CSV ha caducado. Vuelve a subir el archivo.");
            var pending = store.select("SELECT count(*) AS total FROM m2.evaluations WHERE project_id=:project AND state IN ('QUEUED','RUNNING')", Map.of("project", project));
            if (((Number) pending.getFirst().get("total")).longValue() >= 10) throw new QualityProblem(429, "QUEUE_FULL", "Hay diez evaluaciones pendientes. Espera a que finalicen.");
            List<QualityEngine.Rule> definitions = new ArrayList<>();
            List<Map<String, Object>> versions = new ArrayList<>();
            var inputTypes = csv.ruleTypes(project, input);
            var profiles = new LinkedHashMap<String, Object>();
            profiles.put(asset.toString(), inputTypes);
            store.select("SELECT id FROM m2.quality_rules WHERE project_id=:project AND id IN (:ids) ORDER BY id FOR SHARE",
                    Map.of("project", project, "ids", ids.stream().map(UUID::fromString).toList()));
            for (String ruleId : ids) {
                var rule = rules.require(project, uuid(ruleId));
                var version = rules.current(rule);
                if (!rule.enabled() || !rule.assetId().equals(asset) || !version.id().equals(uuid(expected.get(ruleId)))) throw QualityProblem.conflict();
                FieldCompatibility.validate(version.definition().kind(), version.definition().fields(), inputTypes);
                if (Set.of(QualityEngine.Kind.FOREIGN_KEY, QualityEngine.Kind.REFERENCE_EQUALS).contains(version.definition().kind())) {
                    UUID reference = uuid(version.definition().referenceId());
                    profiles.computeIfAbsent(reference.toString(), ignored -> csv.ruleTypes(project, csv.require(project, reference)));
                }
                definitions.add(version.definition());
                var view = rules.versionView(version); view.put("rule_name", rule.name()); versions.add(view);
            }
            QualityEngine.validateWorkload(csv.input(project, asset, inputTypes), definitions, 500000);
            UUID evaluationId = UUID.randomUUID();
            store.execute("""
                    INSERT INTO m2.evaluations(id,project_id,asset_id,actor_id,idempotency_key,request_hash,selected_versions,state,rule_versions,submitted_at,input_profiles)
                    VALUES(:id,:project,:asset,:actor,:key,:hash,CAST(:definitions AS jsonb),'QUEUED',CAST(:versions AS jsonb),:at,CAST(:profiles AS jsonb))
                    """, Map.of("id", evaluationId, "project", project, "asset", asset, "actor", actor, "key", key, "hash", hash,
                    "definitions", store.json(definitions), "versions", store.json(versions), "at", clock.instant(), "profiles", store.json(profiles)));
            store.audit(project, actor, "evaluation.submit", evaluationId, clock.instant());
            return evaluationId;
        });
        dispatch(project, id);
        return detail(actor, project, id);
    }

    private void dispatch(UUID project, UUID id) {
        if (!dispatched.add(id)) return;
        try { workers.execute(() -> { try { evaluate(project, id); } finally { dispatched.remove(id); } }); }
        catch (RejectedExecutionException busy) { dispatched.remove(id); }
    }

    private void evaluate(UUID project, UUID id) {
        var job = store.find(QualityStore.Table.EVALUATIONS, project, id);
        if (job == null) return;
        UUID actor = (UUID) job.get("actor_id"), asset = (UUID) job.get("asset_id");
        if (store.execute("UPDATE m2.evaluations SET state='RUNNING',started_at=:at,revision=revision+1 WHERE project_id=:project AND id=:id AND state='QUEUED'",
                Map.of("at", clock.instant(), "project", project, "id", id)) != 1) return;
        try {
            csv.authorize(actor, project, "m2.evaluations.execute");
            var definitions = List.of(store.decode(job.get("selected_versions"), QualityEngine.Rule[].class));
            var profiles = store.object(job.get("input_profiles"));
            QualityEngine.Input input = references(project, frozenInput(project, asset, profiles), definitions, profiles);
            QualityEngine.Report report = engine.evaluate(input, definitions, clock.instant(), Duration.ofSeconds(20));
            tx.executeWithoutResult(status -> {
                csv.authorize(actor, project, "m2.evaluations.execute");
                if (!csv.available(csv.require(project, asset))) throw new IllegalArgumentException("Entrada caducada durante la evaluación.");
                List<Map<String, Object>> results = new ArrayList<>();
                var versions = store.objects(job.get("rule_versions"));
                for (QualityEngine.Result result : report.results()) {
                    UUID resultId = UUID.randomUUID();
                    var view = new LinkedHashMap<String, Object>();
                    view.put("id", resultId); view.put("rule_version_id", result.ruleVersionId());
                    view.put("candidate_units", result.candidateUnits()); view.put("applicable_units", result.applicableUnits());
                    view.put("numerator", result.numerator()); view.put("denominator", result.denominator());
                    view.put("metric_value", result.value()); view.put("coverage_value", result.coverage());
                    view.put("measurement_state", result.measurementState()); view.put("compliance_state", result.complianceState());
                    var definition = definitions.stream().filter(d -> d.versionId().equals(result.ruleVersionId())).findFirst().orElseThrow();
                    view.put("threshold", definition.threshold()); view.put("minimum_coverage", definition.minimumCoverage());
                    results.add(view);
                    String name = versions.stream().filter(v -> result.ruleVersionId().toString().equals(v.get("id").toString())).findFirst().orElseThrow().get("rule_name").toString();
                    for (var finding : result.findings()) {
                        var params = new LinkedHashMap<String, Object>();
                        params.put("id", UUID.randomUUID()); params.put("project", project); params.put("asset", asset); params.put("evaluation", id);
                        params.put("version", result.ruleVersionId()); params.put("name", name); params.put("dimension", definition.dimension().name());
                        params.put("field", finding.field()); params.put("row", finding.rowNumber()); params.put("code", finding.code());
                        params.put("severity", definition.critical() ? "CRITICAL" : "MEDIUM"); params.put("at", clock.instant());
                        store.execute("""
                                INSERT INTO m2.incidents(id,project_id,asset_id,evaluation_id,rule_version_id,rule_name,dimension,field_name,row_number,problem_code,severity,created_at)
                                VALUES(:id,:project,:asset,:evaluation,:version,:name,:dimension,:field,:row,:code,:severity,:at)
                                """, params);
                    }
                }
                int updated = store.execute("UPDATE m2.evaluations SET state='COMPLETED',quality_outcome=:outcome,report=CAST(:report AS jsonb),finished_at=:at,revision=revision+1 WHERE project_id=:project AND id=:id AND state='RUNNING'",
                        Map.of("outcome", report.qualityOutcome(), "report", store.json(results), "at", clock.instant(), "project", project, "id", id));
                if (updated != 1) throw new IllegalStateException("La ejecución dejó de estar disponible.");
                store.audit(project, actor, "evaluation.complete", id, clock.instant());
            });
        } catch (RuntimeException failure) {
            store.execute("UPDATE m2.evaluations SET state='FAILED',failure_code='EVALUATION_UNAVAILABLE',finished_at=:at,revision=revision+1 WHERE project_id=:project AND id=:id AND state='RUNNING'",
                    Map.of("at", clock.instant(), "project", project, "id", id));
            LoggerFactory.getLogger(getClass()).warn("Evaluación de calidad fallida; project_id={} evaluation_id={} tipo={}", project, id, failure.getClass().getSimpleName());
        }
    }

    private QualityEngine.Input frozenInput(UUID project, UUID asset, Map<String, Object> profiles) {
        return csv.input(project, asset, profiles.containsKey(asset.toString()) ? store.object(profiles.get(asset.toString())) : store.object(csv.require(project, asset).get("column_types")));
    }
    private QualityEngine.Input references(UUID project, QualityEngine.Input input, List<QualityEngine.Rule> definitions, Map<String, Object> profiles) {
        var references = new LinkedHashMap<String, QualityEngine.Reference>();
        for (var rule : definitions) {
            if (rule.kind() != QualityEngine.Kind.REFERENCE_EQUALS && rule.kind() != QualityEngine.Kind.FOREIGN_KEY) continue;
            UUID asset = uuid(rule.referenceId());
            var source = csv.require(project, asset);
            if (!source.get("metadata_version_id").equals(uuid(rule.referenceVersion()))) throw QualityProblem.conflict();
            Map<String, Object> values = new LinkedHashMap<>();
            String keyField = rule.kind() == QualityEngine.Kind.FOREIGN_KEY ? rule.referenceField() : rule.referenceKey();
            for (var row : frozenInput(project, asset, profiles).rows()) {
                Object key = row.get(keyField);
                if (key == null || values.containsKey(key.toString())) throw new IllegalArgumentException("La clave de referencia debe ser única y no nula.");
                values.put(key.toString(), row.get(rule.referenceField()));
            }
            var reference = new QualityEngine.Reference(rule.referenceVersion(), keyField, rule.referenceField(), values);
            var previous = references.put(rule.referenceId(), reference);
            if (previous != null && !previous.equals(reference)) throw new IllegalArgumentException("La misma referencia requiere una única definición por evaluación.");
        }
        return new QualityEngine.Input(input.rows(), input.fields(), input.complete(), references, input.sourceRowNumbers());
    }

    public Map<String, Object> require(UUID project, UUID id) {
        var row = store.find(QualityStore.Table.EVALUATIONS, project, id);
        if (row == null) throw QualityProblem.missing(); return row;
    }
    public Map<String, Object> view(UUID project, Map<String, Object> row) {
        var view = new LinkedHashMap<String, Object>(csv.metadata(csv.require(project, (UUID) row.get("asset_id"))));
        var scope = new LinkedHashMap<>(store.object(view.get("scope")));
        var profiles = store.object(row.get("input_profiles"));
        scope.put("rule_column_types", profiles.getOrDefault(row.get("asset_id").toString(), scope.get("column_types")));
        view.put("scope", scope);
        for (String key : List.of("id", "project_id", "asset_id", "state", "quality_outcome", "submitted_at", "started_at", "finished_at", "failure_code", "revision")) view.put(key, row.get(key));
        return view;
    }
    public Map<String, Object> detail(UUID actor, UUID project, UUID id) {
        csv.authorize(actor, project, "m2.results.read"); return view(project, require(project, id));
    }
    public Map<String, Object> report(UUID actor, UUID project, UUID id) {
        csv.authorize(actor, project, "m2.results.read"); var row = require(project, id);
        return Map.of("evaluation", view(project, row), "results", store.objects(row.get("report")), "rule_versions", store.objects(row.get("rule_versions")));
    }
    public Map<String, Object> overview(UUID actor, UUID project, UUID asset) {
        csv.authorize(actor, project, "m2.results.read"); csv.require(project, asset);
        var latest = store.select("SELECT * FROM m2.evaluations WHERE project_id=:project AND asset_id=:asset ORDER BY submitted_at DESC,id DESC LIMIT 1", Map.of("project", project, "asset", asset));
        var rows = store.select("""
                SELECT DISTINCT ON (v->>'dimension') e.*,v->>'dimension' AS dimension
                FROM m2.evaluations e CROSS JOIN LATERAL jsonb_array_elements(e.rule_versions) v
                WHERE e.project_id=:project AND e.asset_id=:asset AND e.state='COMPLETED'
                ORDER BY v->>'dimension',e.submitted_at DESC,e.id DESC
                """, Map.of("project", project, "asset", asset));
        var sources = new LinkedHashMap<String, Object>();
        var results = new LinkedHashMap<String, Map<String, Object>>();
        var versions = new LinkedHashMap<String, Map<String, Object>>();
        for (var row : rows) {
            String dimension = row.get("dimension").toString(); sources.put(dimension, view(project, row));
            for (var version : store.objects(row.get("rule_versions"))) {
                if (!dimension.equals(version.get("dimension"))) continue;
                String versionId = version.get("id").toString(); versions.put(versionId, version);
                store.objects(row.get("report")).stream().filter(result -> versionId.equals(result.get("rule_version_id").toString()))
                        .forEach(result -> results.put(result.get("id").toString(), result));
            }
        }
        var response = new LinkedHashMap<String, Object>();
        response.put("latest_evaluation", latest.isEmpty() ? null : view(project, latest.getFirst()));
        response.put("dimension_evaluations", sources); response.put("results", List.copyOf(results.values()));
        response.put("rule_versions", List.copyOf(versions.values())); return response;
    }

    public void delete(UUID actor, UUID project, UUID id, long revision) {
        csv.authorize(actor, project, "m2.evaluations.delete");
        tx.executeWithoutResult(status -> {
            var row = require(project, id);
            if (Set.of("QUEUED", "RUNNING").contains(row.get("state"))) throw new QualityProblem(409, "EVALUATION_PENDING", "Espera a que termine la evaluación.");
            if (store.execute("DELETE FROM m2.evaluations WHERE project_id=:project AND id=:id AND revision=:revision AND state IN ('COMPLETED','FAILED')",
                    Map.of("project", project, "id", id, "revision", revision)) != 1) throw QualityProblem.conflict();
            store.audit(project, actor, "evaluation.delete", id, clock.instant());
        });
    }

    @Scheduled(fixedDelayString = "${m2.worker.poll-ms:2000}")
    public void maintain() {
        if (!maintenanceEnabled) return;
        for (UUID project : store.maintenanceProjects()) {
            csv.expire(project, clock.instant());
            store.execute("UPDATE m2.evaluations SET state='FAILED',failure_code='WORKER_INTERRUPTED',finished_at=:at,revision=revision+1 WHERE project_id=:project AND state='RUNNING' AND started_at<:cutoff",
                    Map.of("at", clock.instant(), "cutoff", clock.instant().minus(Duration.ofMinutes(2)), "project", project));
            for (var pending : store.select("SELECT id FROM m2.evaluations WHERE project_id=:project AND state='QUEUED' ORDER BY submitted_at,id LIMIT 10", Map.of("project", project))) dispatch(project, (UUID) pending.get("id"));
        }
    }
    @PreDestroy public void close() { workers.shutdownNow(); }
}
