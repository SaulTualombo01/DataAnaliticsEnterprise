package org.dataanaliticsent.Calidad.Aplicacion;
import java.time.Clock;
import java.util.*;
import org.dataanaliticsent.Calidad.Dominio.QualityEngine;
import org.dataanaliticsent.Calidad.Infraestructura.QualityStore;
import org.springframework.stereotype.Service;

/** Publicación común: resultado e incidencias se confirman en la misma transacción del llamante. */
@Service
public class QualityReportWriter {
    private final QualityStore store;
    private final Clock clock;
    public QualityReportWriter(QualityStore store, Clock clock) { this.store = store; this.clock = clock; }
    public void complete(UUID project, UUID actor, UUID asset, UUID id, List<QualityEngine.Rule> definitions,
                         List<Map<String, Object>> versions, QualityEngine.Report report) {
                List<Map<String, Object>> results = new ArrayList<>();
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
    }
}
