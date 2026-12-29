package org.dataanaliticsent.Calidad.Aplicacion;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.dataanaliticsent.Calidad.Dominio.Workflow;
import org.dataanaliticsent.Calidad.Infraestructura.CsvCipher;
import org.dataanaliticsent.Calidad.Infraestructura.QualityStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static org.dataanaliticsent.Calidad.Aplicacion.QualityRulesService.*;

@Service
public class QualityIncidentsService {
    private final QualityStore store;
    private final CsvQualityService csv;
    private final CsvCipher cipher;
    private final Clock clock;
    public QualityIncidentsService(QualityStore store, CsvQualityService csv, CsvCipher cipher, Clock clock) {
        this.store = store; this.csv = csv; this.cipher = cipher; this.clock = clock;
    }
    public Map<String, Object> require(UUID project, UUID id) {
        var incident = store.find(QualityStore.Table.INCIDENTS, project, id);
        if (incident == null) throw QualityProblem.missing(); return incident;
    }
    public Map<String, Object> view(Map<String, Object> row) {
        var view = new LinkedHashMap<String, Object>();
        for (String key : List.of("id", "project_id", "asset_id", "evaluation_id", "rule_version_id", "rule_name", "dimension", "field_name", "problem_code", "status", "severity", "revision", "created_at")) view.put(key, row.get(key));
        view.put("record_reference", row.get("row_number").toString()); return view;
    }
    public List<Map<String, Object>> events(UUID actor, UUID project, UUID id) {
        csv.authorize(actor, project, "m2.incidents.manage"); require(project, id);
        return store.select("SELECT * FROM m2.incident_events WHERE project_id=:project AND incident_id=:id ORDER BY created_at,id LIMIT 1000", Map.of("project", project, "id", id))
                .stream().map(row -> {
                    var view = new LinkedHashMap<String, Object>();
                    for (String key : List.of("id", "project_id", "incident_id", "actor_id", "from_status", "to_status", "created_at")) view.put(key, row.get(key));
                    Object comment = row.get("comment_ciphertext");
                    view.put("comment", comment == null ? null : cipher.decrypt(comment.toString(), project, (UUID) row.get("id")));
                    return (Map<String, Object>) view;
                }).toList();
    }
    @Transactional
    public Map<String, Object> follow(UUID actor, UUID project, UUID id, long revision, Map<String, Object> body) {
        csv.authorize(actor, project, "m2.incidents.manage"); keys(body, "status", "comment");
        var incident = require(project, id); String target = text(body.get("status"), 30);
        if (!Workflow.incidentTransition(incident.get("status").toString(), target)) throw new QualityProblem(409, "INVALID_TRANSITION", "Esa transición no está permitida.");
        String comment = body.get("comment") == null || "".equals(body.get("comment")) ? null : text(body.get("comment"), 2000);
        if (store.execute("UPDATE m2.incidents SET status=:status,revision=revision+1 WHERE project_id=:project AND id=:id AND revision=:revision",
                Map.of("status", target, "project", project, "id", id, "revision", revision)) != 1) throw QualityProblem.conflict();
        UUID event = UUID.randomUUID();
        var parameters = new LinkedHashMap<String, Object>();
        parameters.put("id", event); parameters.put("project", project); parameters.put("incident", id); parameters.put("actor", actor);
        parameters.put("from", incident.get("status")); parameters.put("to", target); parameters.put("at", clock.instant());
        parameters.put("comment", comment == null ? null : cipher.encrypt(comment, project, event));
        store.execute("INSERT INTO m2.incident_events(id,project_id,incident_id,actor_id,from_status,to_status,comment_ciphertext,created_at) VALUES(:id,:project,:incident,:actor,:from,:to,:comment,:at)", parameters);
        store.audit(project, actor, "incident.follow", id, clock.instant());
        return view(require(project, id));
    }
    @Transactional
    public Map<String, Object> evidence(UUID actor, UUID project, UUID id) {
        csv.authorize(actor, project, "m2.evidence.read"); var incident = require(project, id);
        UUID asset = (UUID) incident.get("asset_id");
        var evaluation = store.find(QualityStore.Table.EVALUATIONS, project, (UUID) incident.get("evaluation_id"));
        if (evaluation == null) throw QualityProblem.missing();
        if (evaluation.get("origin") != null) {
            store.audit(project, actor, "evidence.unavailable", id, clock.instant());
            return Map.of("available", false, "reason", "La lectura TC13 fue live. No se conserva evidencia; el recibo y los resultados siguen disponibles.",
                    "read_id", evaluation.get("read_id"), "row_reference_kind", "TC13_ROW_NUMBER");
        }
        var source = csv.require(project, asset);
        store.audit(project, actor, "evidence.read", id, clock.instant());
        if (!csv.available(source)) return Map.of("available", false, "reason", "El CSV original ha caducado; se conserva el resultado histórico.");
        var profiles = store.object(evaluation.get("input_profiles"));
        var input = csv.input(project, asset, profiles.containsKey(asset.toString()) ? store.object(profiles.get(asset.toString())) : store.object(source.get("column_types")));
        int index = input.sourceRowNumbers().indexOf(((Number) incident.get("row_number")).longValue());
        if (index < 0) return Map.of("available", false, "reason", "No se encuentra la fila en la entrada conservada.");
        var versions = store.objects(evaluation.get("rule_versions"));
        var version = versions.stream().filter(v -> v.get("id").toString().equals(incident.get("rule_version_id").toString())).findFirst().orElseThrow(QualityProblem::missing);
        var definition = object(version.get("definition"));
        var fields = "REQUIRED".equals(definition.get("kind"))
                ? List.of(incident.get("field_name").toString()) : strings(definition.get("fields"));
        var values = new LinkedHashMap<String, Object>();
        for (String field : fields) values.put(field, input.rows().get(index).get(field));
        return Map.of("available", true, "values", values, "captured_at", source.get("acquired_at"), "record_reference", incident.get("row_number").toString());
    }
}
