package org.dataanaliticsent.Calidad.Presentacion;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.dataanaliticsent.Calidad.Aplicacion.*;
import org.dataanaliticsent.Calidad.Dominio.CsvParser;
import org.dataanaliticsent.Calidad.Infraestructura.QualityStore;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import static org.dataanaliticsent.Calidad.Aplicacion.QualityRulesService.*;

@RestController
@RequestMapping("/api/v1/projects/{project}")
public class QualityController {
    private final IdentidadActualApi identity;
    private final CsvQualityService csv;
    private final QualityRulesService rules;
    private final QualityEvaluationsService evaluations;
    private final QualityIncidentsService incidents;
    private final QualityStore store;
    private final QualityInputCatalog inputs;
    private final Tc13EvaluationsService tc13;
    public QualityController(IdentidadActualApi identity, CsvQualityService csv, QualityRulesService rules,
                              QualityEvaluationsService evaluations, QualityIncidentsService incidents, QualityStore store, QualityInputCatalog inputs, Tc13EvaluationsService tc13) {
        this.identity = identity; this.csv = csv; this.rules = rules; this.evaluations = evaluations; this.incidents = incidents; this.store = store; this.inputs = inputs; this.tc13 = tc13;
    }
    @GetMapping("/quality-assets")
    public ResponseEntity<?> assets(@PathVariable UUID project, HttpServletRequest request) {
        csv.authorize(identity.usuarioId(), project, "m2.results.read");
        var rows = store.select("SELECT * FROM m2.csv_inputs WHERE project_id=:project ORDER BY acquired_at DESC,id LIMIT 1000", Map.of("project", project));
        var assets = new java.util.ArrayList<>(rows.stream().map(csv::assetView).toList());
        for (var row : store.select("SELECT DISTINCT ON (asset_id) asset_id,origin FROM m2.evaluations WHERE project_id=:project AND origin IS NOT NULL ORDER BY asset_id,submitted_at DESC,id DESC LIMIT 1000", Map.of("project", project))) {
            var origin = store.object(row.get("origin")); var scope = object(origin.get("scope"));
            var asset = new LinkedHashMap<String, Object>(origin);
            asset.put("id", row.get("asset_id")); asset.put("name", scope.get("name"));
            asset.put("fields", scope.get("headers")); asset.put("source_kind", "TC13");
            assets.add(asset);
        }
        return response(assets, request, 200);
    }
    @PostMapping(value = "/csv-inputs/preview", consumes = "multipart/form-data")
    public ResponseEntity<?> preview(@PathVariable UUID project, @RequestParam MultipartFile file,
                                      @RequestParam(defaultValue = "AUTO") String separator, HttpServletRequest request) throws java.io.IOException {
        csv.authorize(identity.usuarioId(), project, "m2.inputs.upload");
        return response(csv.preview(identity.usuarioId(), project, file.getBytes(), separator), request, 200);
    }
    @PostMapping(value = "/csv-inputs", consumes = "multipart/form-data")
    public ResponseEntity<?> upload(@PathVariable UUID project, @RequestParam MultipartFile file,
                                     @RequestParam(required = false) String name, @RequestParam(defaultValue = "AUTO") String separator,
                                     @RequestParam(name = "column_types", defaultValue = "{}") String types, HttpServletRequest request) throws java.io.IOException {
        UUID actor = identity.usuarioId(); csv.authorize(actor, project, "m2.inputs.upload");
        var parsed = new LinkedHashMap<String, CsvParser.ColumnType>();
        try { store.object(types).forEach((key, value) -> parsed.put(key, CsvParser.ColumnType.valueOf(value.toString()))); }
        catch (RuntimeException invalid) { throw new IllegalArgumentException("Los tipos deben ser un objeto con valores TEXT, NUMBER, EMAIL o DATE."); }
        var asset = csv.upload(actor, project, file.getOriginalFilename(), name, separator, parsed, file.getBytes());
        return response(asset, request, Boolean.TRUE.equals(asset.get("import_reused")) ? 200 : 201);
    }
    @GetMapping("/assets/{asset}/input")
    public ResponseEntity<?> input(@PathVariable UUID project, @PathVariable UUID asset, HttpServletRequest request) {
        csv.authorize(identity.usuarioId(), project, "m2.results.read");
        return response(inputs.metadata(project, asset), request, 200);
    }
    @GetMapping("/assets/{asset}/quality-overview")
    public ResponseEntity<?> overview(@PathVariable UUID project, @PathVariable UUID asset, HttpServletRequest request) {
        return response(evaluations.overview(identity.usuarioId(), project, asset), request, 200);
    }
    @GetMapping("/quality-rules")
    public ResponseEntity<?> rules(@PathVariable UUID project, @RequestParam Map<String, String> query, HttpServletRequest request) {
        keys(query, "asset_id", "q", "enabled", "page", "page_size");
        var page = page(query);
        Boolean enabled = query.containsKey("enabled") ? boolText(query.get("enabled")) : null;
        return paged(rules.list(identity.usuarioId(), project, uuid(query.get("asset_id")), query.get("q"), enabled, page.offset(), page.size() + 1), page, request);
    }
    @PostMapping("/quality-rules")
    public ResponseEntity<?> createRule(@PathVariable UUID project, @RequestBody Map<String, Object> body, HttpServletRequest request) {
        return response(rules.create(identity.usuarioId(), project, body), request, 201);
    }
    @GetMapping("/quality-rules/{id}")
    public ResponseEntity<?> rule(@PathVariable UUID project, @PathVariable UUID id, HttpServletRequest request) {
        return response(rules.detail(identity.usuarioId(), project, id), request, 200);
    }
    @PatchMapping(value = "/quality-rules/{id}", consumes = "application/merge-patch+json")
    public ResponseEntity<?> patchRule(@PathVariable UUID project, @PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String revision,
                                        @RequestBody Map<String, Object> body, HttpServletRequest request) {
        return response(rules.patch(identity.usuarioId(), project, id, revision(revision), body), request, 200);
    }
    @PostMapping("/quality-rules/{id}/versions")
    public ResponseEntity<?> version(@PathVariable UUID project, @PathVariable UUID id, @RequestHeader(value = "If-Match", required = false) String revision,
                                      @RequestBody Map<String, Object> body, HttpServletRequest request) {
        return response(rules.version(identity.usuarioId(), project, id, revision(revision), body), request, 201);
    }
    @PostMapping("/quality-evaluations")
    public ResponseEntity<?> evaluate(@PathVariable UUID project, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                       @RequestBody Map<String, Object> body, HttpServletRequest request) {
        return response("TC13_LIVE".equals(body.get("input_kind"))
                ? tc13.submit(identity.usuarioId(), project, uuid(key), body)
                : evaluations.submit(identity.usuarioId(), project, uuid(key), body), request, 202);
    }
    @GetMapping("/quality-evaluations")
    public ResponseEntity<?> history(@PathVariable UUID project, @RequestParam Map<String, String> query, HttpServletRequest request) {
        keys(query, "asset_id", "state", "date_from", "date_to", "page", "page_size");
        if (query.containsKey("state") && !List.of("QUEUED", "RUNNING", "COMPLETED", "FAILED").contains(query.get("state"))) throw new IllegalArgumentException("Estado no válido.");
        csv.authorize(identity.usuarioId(), project, "m2.results.read"); var page = page(query);
        var rows = store.list(QualityStore.Table.EVALUATIONS, project, assets(project), query, page.offset(), page.size() + 1);
        return paged(rows.stream().map(row -> evaluations.view(project, row)).toList(), page, request);
    }
    @GetMapping("/quality-evaluations/{id}")
    public ResponseEntity<?> evaluation(@PathVariable UUID project, @PathVariable UUID id, HttpServletRequest request) {
        return response(evaluations.detail(identity.usuarioId(), project, id), request, 200);
    }
    @GetMapping("/quality-evaluations/{id}/results")
    public ResponseEntity<?> results(@PathVariable UUID project, @PathVariable UUID id, HttpServletRequest request) {
        return response(evaluations.report(identity.usuarioId(), project, id), request, 200);
    }
    @DeleteMapping("/quality-evaluations/{id}")
    public ResponseEntity<?> delete(@PathVariable UUID project, @PathVariable UUID id,
                                     @RequestHeader(value = "If-Match", required = false) String revision) {
        evaluations.delete(identity.usuarioId(), project, id, revision(revision)); return ResponseEntity.noContent().header("Cache-Control", "no-store").build();
    }
    @GetMapping("/quality-incidents")
    public ResponseEntity<?> incidents(@PathVariable UUID project, @RequestParam Map<String, String> query, HttpServletRequest request) {
        keys(query, "asset_id", "evaluation_id", "status", "severity", "dimension", "q", "page", "page_size");
        if (query.containsKey("status") && !List.of("OPEN", "IN_PROGRESS", "RESOLVED", "DISMISSED").contains(query.get("status"))) throw new IllegalArgumentException("Estado no válido.");
        if (query.containsKey("severity") && !List.of("LOW", "MEDIUM", "HIGH", "CRITICAL").contains(query.get("severity"))) throw new IllegalArgumentException("Gravedad no válida.");
        if (query.containsKey("dimension")) org.dataanaliticsent.Calidad.Dominio.QualityEngine.Dimension.valueOf(query.get("dimension"));
        csv.authorize(identity.usuarioId(), project, "m2.incidents.manage"); var page = page(query);
        var rows = store.list(QualityStore.Table.INCIDENTS, project, assets(project), query, page.offset(), page.size() + 1);
        return paged(rows.stream().map(incidents::view).toList(), page, request);
    }
    @GetMapping("/quality-incidents/{id}/events")
    public ResponseEntity<?> events(@PathVariable UUID project, @PathVariable UUID id, HttpServletRequest request) {
        return response(incidents.events(identity.usuarioId(), project, id), request, 200);
    }
    @PostMapping("/quality-incidents/{id}/events")
    public ResponseEntity<?> follow(@PathVariable UUID project, @PathVariable UUID id,
                                     @RequestHeader(value = "If-Match", required = false) String revision, @RequestBody Map<String, Object> body, HttpServletRequest request) {
        return response(incidents.follow(identity.usuarioId(), project, id, revision(revision), body), request, 200);
    }
    @GetMapping("/quality-incidents/{id}/evidence")
    public ResponseEntity<?> evidence(@PathVariable UUID project, @PathVariable UUID id, HttpServletRequest request) {
        return response(incidents.evidence(identity.usuarioId(), project, id), request, 200);
    }

    private List<UUID> assets(UUID project) {
        return store.select("SELECT id FROM m2.csv_inputs WHERE project_id=:project UNION SELECT asset_id AS id FROM m2.evaluations WHERE project_id=:project AND origin IS NOT NULL", Map.of("project", project)).stream().map(row -> (UUID) row.get("id")).toList();
    }
    private record Page(int number, int size) { int offset() { return Math.multiplyExact(number - 1, size); } }
    private Page page(Map<String, String> query) {
        for (String value : query.values()) if (value.length() > 160) throw new IllegalArgumentException("Filtro demasiado largo.");
        int number = Integer.parseInt(query.getOrDefault("page", "1")), size = Integer.parseInt(query.getOrDefault("page_size", "25"));
        if (number < 1 || number > 1000000 || size < 1 || size > 100) throw new IllegalArgumentException("Página no válida.");
        return new Page(number, size);
    }
    private boolean boolText(String value) {
        if (!List.of("true", "false").contains(value)) throw new IllegalArgumentException("Filtro de estado inválido."); return Boolean.parseBoolean(value);
    }
    private long revision(String value) {
        if (value == null) throw new QualityProblem(428, "PRECONDITION_REQUIRED", "Actualiza el recurso y envía If-Match.");
        if (!value.matches("\"[0-9]{1,18}\"")) throw new IllegalArgumentException("If-Match no válido.");
        return Long.parseLong(value.substring(1, value.length() - 1));
    }
    private ResponseEntity<?> paged(List<Map<String, Object>> rows, Page page, HttpServletRequest request) {
        var result = rows.stream().limit(page.size()).toList();
        return response(result, request, 200, Map.of("page_info", Map.of("page", page.number(), "page_size", page.size(), "returned_count", result.size(), "has_next", rows.size() > page.size())));
    }
    private ResponseEntity<?> response(Object data, HttpServletRequest request, int status) { return response(data, request, status, Map.of()); }
    private ResponseEntity<?> response(Object data, HttpServletRequest request, int status, Map<String, Object> extra) {
        var meta = new LinkedHashMap<String, Object>(extra); meta.put("request_id", ProblemasHttp.requestId(request));
        var builder = ResponseEntity.status(status).header("Cache-Control", "no-store").header("X-Request-ID", ProblemasHttp.requestId(request));
        if (data instanceof Map<?, ?> map && map.get("revision") instanceof Number revision) builder.eTag("\"" + revision + "\"");
        return builder.body(Map.of("data", data, "meta", meta));
    }
}
