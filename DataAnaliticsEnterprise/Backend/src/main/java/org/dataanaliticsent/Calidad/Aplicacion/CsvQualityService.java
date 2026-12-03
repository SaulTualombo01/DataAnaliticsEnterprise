package org.dataanaliticsent.Calidad.Aplicacion;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.dataanaliticsent.Calidad.Dominio.CsvParser;
import org.dataanaliticsent.Calidad.Dominio.FieldCompatibility;
import org.dataanaliticsent.Calidad.Dominio.QualityEngine;
import org.dataanaliticsent.Calidad.Infraestructura.CsvCipher;
import org.dataanaliticsent.Calidad.Infraestructura.QualityStore;
import org.dataanaliticsent.TroncoComun.autorizacion.AutorizacionApi;
import org.dataanaliticsent.TroncoComun.autorizacion.SolicitudAcceso;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CsvQualityService {
    private final QualityStore store;
    private final CsvCipher cipher;
    private final AutorizacionApi access;
    private final Clock clock;
    private final CsvParser parser = new CsvParser();
    public CsvQualityService(QualityStore store, CsvCipher cipher, AutorizacionApi access, Clock clock) {
        this.store = store; this.cipher = cipher; this.access = access; this.clock = clock;
    }

    public void authorize(UUID actor, UUID project, String permission) {
        // Los CSV locales requieren alcance de proyecto; no se hacen pasar por activos M1.
        access.exigir(actor, SolicitudAcceso.proyecto(permission, project));
    }

    public Map<String, Object> preview(UUID actor, UUID project, byte[] bytes, String separator) {
        authorize(actor, project, "m2.inputs.upload");
        var value = parse(bytes, separator);
        return Map.of("headers", value.headers(), "row_count", value.records().size(), "byte_count", bytes.length,
                "sha256", hash(bytes), "preview_rows", value.records().stream().limit(5).toList(), "suggested_column_types", FieldCompatibility.suggest(value));
    }

    @Transactional
    public Map<String, Object> upload(UUID actor, UUID project, String filename, String name, String separator,
                                      Map<String, CsvParser.ColumnType> types, byte[] bytes) {
        authorize(actor, project, "m2.inputs.upload");
        cipher.requireConfigured();
        var value = parse(bytes, separator);
        value.input(types);
        var normalizedTypes = new TreeMap<String, CsvParser.ColumnType>();
        var suggestions = FieldCompatibility.suggest(value);
        value.headers().forEach(field -> normalizedTypes.put(field, types.getOrDefault(field, suggestions.get(field))));
        String cleanFilename = filename == null ? "archivo.csv" : filename.replace('\\', '/');
        cleanFilename = cleanFilename.substring(cleanFilename.lastIndexOf('/') + 1);
        String title = name == null || name.isBlank() ? cleanFilename : name.strip();
        if (title.isBlank() || title.length() > 160 || cleanFilename.length() > 255 || title.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("El nombre admite entre 1 y 160 caracteres.");
        }
        Instant now = clock.instant();
        store.select("SELECT pg_advisory_xact_lock(hashtextextended(:project,61))", Map.of("project", project.toString()));
        expire(project, now);
        String digest = hash(bytes), typesHash = hash((store.json(normalizedTypes) + "|" + value.delimiter()).getBytes(StandardCharsets.UTF_8));
        var duplicates = store.select("SELECT * FROM m2.csv_inputs WHERE project_id=:project AND content_hash=:hash AND types_hash=:types AND active",
                Map.of("project", project, "hash", digest, "types", typesHash));
        if (!duplicates.isEmpty()) {
            var view = assetView(duplicates.getFirst()); view.put("import_reused", true); return view;
        }
        UUID id = UUID.randomUUID();
        var parameters = new LinkedHashMap<String, Object>();
        parameters.put("id", id); parameters.put("project", project); parameters.put("source", UUID.randomUUID());
        parameters.put("metadata", UUID.randomUUID()); parameters.put("input", UUID.randomUUID());
        parameters.put("name", title); parameters.put("filename", cleanFilename); parameters.put("hash", digest);
        parameters.put("typesHash", typesHash); parameters.put("types", store.json(normalizedTypes)); parameters.put("headers", store.json(value.headers()));
        parameters.put("rows", value.records().size()); parameters.put("bytes", bytes.length); parameters.put("separator", separator);
        parameters.put("confirmed", !types.isEmpty());
        parameters.put("at", now); parameters.put("expires", now.plus(Duration.ofDays(30))); parameters.put("actor", actor);
        parameters.put("data", cipher.encrypt(new String(bytes, StandardCharsets.UTF_8), project, id));
        store.execute("""
                INSERT INTO m2.csv_inputs(id,project_id,source_id,metadata_version_id,input_ref_id,name,filename,content_hash,types_hash,
                    column_types,headers,row_count,byte_count,separator,acquired_at,expires_at,data_ciphertext,created_by,types_confirmed)
                VALUES(:id,:project,:source,:metadata,:input,:name,:filename,:hash,:typesHash,CAST(:types AS jsonb),CAST(:headers AS jsonb),
                    :rows,:bytes,:separator,:at,:expires,:data,:actor,:confirmed)
                """, parameters);
        store.audit(project, actor, "csv.upload", id, now);
        var view = assetView(require(project, id)); view.put("import_reused", false); return view;
    }

    public CsvParser.Parsed parse(byte[] bytes, String separator) { return parser.parse(bytes, separator, 10000, 10485760); }
    public Map<String, Object> require(UUID project, UUID asset) {
        var input = store.find(QualityStore.Table.CSV_INPUTS, project, asset);
        if (input == null) throw QualityProblem.missing();
        return input;
    }

    public QualityEngine.Input input(UUID project, UUID asset) {
        var source = require(project, asset);
        var parsed = parsed(project, source);
        return parsed.input(ruleTypes(source, parsed));
    }
    public QualityEngine.Input input(UUID project, UUID asset, Map<String, ?> frozenTypes) {
        return parsed(project, require(project, asset)).input(columnTypes(frozenTypes));
    }
    private CsvParser.Parsed parsed(UUID project, Map<String, Object> source) {
        if (!available(source)) throw new QualityProblem(410, "INPUT_EXPIRED", "El CSV ha caducado. Vuelve a subir el archivo.");
        return parse(cipher.decrypt(source.get("data_ciphertext").toString(), project, (UUID) source.get("id")).getBytes(StandardCharsets.UTF_8), source.get("separator").toString());
    }
    private Map<String, CsvParser.ColumnType> columnTypes(Map<String, ?> values) {
        Map<String, CsvParser.ColumnType> types = new LinkedHashMap<>();
        values.forEach((field, type) -> types.put(field, CsvParser.ColumnType.valueOf(type.toString())));
        return types;
    }
    public Map<String, CsvParser.ColumnType> ruleTypes(UUID project, Map<String, Object> source) {
        if (Boolean.TRUE.equals(source.get("types_confirmed")) || !available(source)) return columnTypes(store.object(source.get("column_types")));
        return ruleTypes(source, parsed(project, source));
    }
    private Map<String, CsvParser.ColumnType> ruleTypes(Map<String, Object> source, CsvParser.Parsed parsed) {
        var declared = columnTypes(store.object(source.get("column_types")));
        if (!Boolean.TRUE.equals(source.get("types_confirmed"))) {
            var suggested = FieldCompatibility.suggest(parsed);
            declared.replaceAll((field, type) -> type == CsvParser.ColumnType.TEXT ? suggested.getOrDefault(field, type) : type);
        }
        return declared;
    }
    public Map<String, Object> ruleMetadata(UUID project, UUID asset) {
        var source = require(project, asset);
        var result = metadata(source);
        var scope = new LinkedHashMap<>(store.object(result.get("scope")));
        scope.put("rule_column_types", ruleTypes(project, source));
        scope.put("types_confirmed", Boolean.TRUE.equals(source.get("types_confirmed")));
        result.put("scope", scope);
        return result;
    }

    public boolean available(Map<String, Object> row) { return row.get("data_ciphertext") != null && ((Instant) row.get("expires_at")).isAfter(clock.instant()); }
    public Map<String, Object> metadata(Map<String, Object> row) {
        var value = new LinkedHashMap<String, Object>();
        value.put("asset_id", row.get("id")); value.put("metadata_version_id", row.get("metadata_version_id"));
        value.put("local_input_id", row.get("input_ref_id")); value.put("input_availability", available(row) ? "AVAILABLE" : "EXPIRED");
        value.put("input_row_count", row.get("row_count")); value.put("input_byte_count", row.get("byte_count"));
        value.put("input_acquired_at", row.get("acquired_at")); value.put("input_expires_at", row.get("expires_at"));
        value.put("input_complete", true); value.put("input_kind", "M2_CSV_UPLOAD");
        value.put("scope", Map.of("kind", "CSV", "filename", row.get("filename"), "headers", store.strings(row.get("headers")),
                "separator", row.get("separator"), "column_types", store.object(row.get("column_types"))));
        return value;
    }
    public Map<String, Object> assetView(Map<String, Object> row) {
        var value = new LinkedHashMap<String, Object>(metadata(row));
        for (String key : List.of("id", "project_id", "source_id", "metadata_version_id", "name", "row_count")) value.put(key, row.get(key));
        value.put("display_name", row.get("name") + " · " + row.get("id").toString().substring(0, 8));
        value.put("fields", store.strings(row.get("headers"))); value.put("source_kind", "CSV");
        return value;
    }
    public void expire(UUID project, Instant now) {
        store.execute("UPDATE m2.csv_inputs SET data_ciphertext=NULL,active=false WHERE project_id=:project AND expires_at<=:at AND (data_ciphertext IS NOT NULL OR active)",
                Map.of("project", project, "at", now));
    }
    public static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
