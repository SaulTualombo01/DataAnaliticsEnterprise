package org.dataanaliticsent.Catalogo.internal.presentacion;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashSet;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.dataanaliticsent.Catalogo.JsonApi;
import org.dataanaliticsent.Catalogo.JsonException;
import org.dataanaliticsent.TroncoComun.errores.ProblemasHttp;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@RestController
public class JsonController {
    private static final int MAX_FILE = 10485760, MAX_BODY = 4096;
    private static final JsonMapper JSON = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private final JsonApi api;
    private final ProblemasHttp salida;
    public JsonController(JsonApi api, ProblemasHttp salida) { this.api = api; this.salida = salida; }

    record ArchivoHttp(UUID id, UUID project_id, long size_bytes, String sha256, String encoding, String records_pointer,
        int field_count, int sampled_records, boolean sample_complete, Instant created_at) {}
    record DescubrimientoHttp(UUID execution_id, UUID project_id, UUID source_id, long source_revision, UUID asset_id,
        UUID metadata_version_id, String outcome, int field_count, int sampled_records, boolean sample_complete, Instant completed_at) {}

    @PostMapping("/api/v1/projects/{project_id}/json-files")
    public void cargar(@PathVariable String project_id, HttpServletRequest req, HttpServletResponse res) throws IOException {
        ParametrosCatalogo.query(req, Set.of("records_pointer"));
        exigirJson(req);
        if (req.getContentLengthLong() > MAX_FILE) throw new JsonException(JsonException.Codigo.TOO_LARGE);
        String encoding = req.getHeader("Content-Encoding");
        if (encoding != null && !encoding.equalsIgnoreCase("identity")) throw new JsonException(JsonException.Codigo.FORMAT);
        var f = api.cargar(ParametrosCatalogo.id(project_id, "path", "project_id"),
            Objects.requireNonNullElse(req.getParameter("records_pointer"), ""), req.getInputStream());
        res.setStatus(201);
        salida.datos(req, res, new ArchivoHttp(f.id(), f.projectId(), f.sizeBytes(), f.sha256(), "utf-8", f.recordsPointer(),
            f.fieldCount(), f.sampledRecords(), f.sampleComplete(), f.createdAt()));
    }

    @PostMapping("/api/v1/projects/{project_id}/sources/{source_id}/json-discoveries")
    public void descubrir(@PathVariable String project_id, @PathVariable String source_id, HttpServletRequest req, HttpServletResponse res) throws IOException {
        ParametrosCatalogo.query(req, Set.of());
        exigirJson(req);
        byte[] body = req.getInputStream().readNBytes(MAX_BODY + 1);
        if (body.length > MAX_BODY) throw new JsonException(JsonException.Codigo.TOO_LARGE);
        var r = api.descubrir(ParametrosCatalogo.id(project_id, "path", "project_id"), ParametrosCatalogo.id(source_id, "path", "source_id"), revision(body));
        res.setStatus(201);
        salida.datos(req, res, new DescubrimientoHttp(r.executionId(), r.projectId(), r.sourceId(), r.sourceRevision(), r.assetId(), r.metadataVersionId(),
            r.outcome().toLowerCase(Locale.ROOT), r.fieldCount(), r.sampledRecords(), r.sampleComplete(), r.completedAt()));
    }

    private static long revision(byte[] body) {
        try {
            var n = JSON.readTree(body);
            if (n != null && n.isObject() && new HashSet<>(n.propertyNames()).equals(Set.of("expected_revision"))) {
                var v = n.get("expected_revision");
                if (v.isIntegralNumber() && v.canConvertToLong() && v.longValue() >= 0) return v.longValue();
            }
        } catch (JacksonException e) { throw new JsonException(JsonException.Codigo.INVALID); }
        throw new JsonException(JsonException.Codigo.INVALID);
    }

    private static void exigirJson(HttpServletRequest req) {
        try {
            var type = MediaType.parseMediaType(Objects.requireNonNullElse(req.getContentType(), ""));
            if (type.equalsTypeAndSubtype(MediaType.APPLICATION_JSON) && Set.of("charset").containsAll(type.getParameters().keySet())
                && (type.getCharset() == null || type.getCharset().equals(StandardCharsets.UTF_8))) return;
        } catch (IllegalArgumentException e) { throw new JsonException(JsonException.Codigo.FORMAT); }
        throw new JsonException(JsonException.Codigo.FORMAT);
    }
}
