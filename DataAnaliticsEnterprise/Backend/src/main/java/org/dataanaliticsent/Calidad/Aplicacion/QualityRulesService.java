package org.dataanaliticsent.Calidad.Aplicacion;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.dataanaliticsent.Calidad.Dominio.QualityEngine;
import org.dataanaliticsent.Calidad.Dominio.FieldCompatibility;
import org.dataanaliticsent.Calidad.Dominio.QualityRule;
import org.dataanaliticsent.Calidad.Dominio.RuleVersion;
import org.dataanaliticsent.Calidad.Infraestructura.QualityStore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class QualityRulesService {
    private final RuleRepository rules;
    private final CsvQualityService csv;
    private final QualityStore store;
    private final Clock clock;
    private final QualityInputCatalog inputs;
    public QualityRulesService(RuleRepository rules, CsvQualityService csv, QualityStore store, Clock clock, QualityInputCatalog inputs) {
        this.rules = rules; this.csv = csv; this.store = store; this.clock = clock; this.inputs = inputs;
    }

    public List<Map<String, Object>> list(UUID actor, UUID project, UUID asset, String search, Boolean enabled, int offset, int limit) {
        csv.authorize(actor, project, "m2.results.read"); inputs.metadata(project, asset);
        String sql = "SELECT id FROM m2.quality_rules WHERE project_id=:project AND asset_id=:asset";
        var params = new LinkedHashMap<String, Object>(Map.of("project", project, "asset", asset, "offset", offset, "limit", limit));
        if (search != null && !search.isBlank()) { sql += " AND strpos(lower(name),lower(:search))>0"; params.put("search", search); }
        if (enabled != null) { sql += " AND enabled=:enabled"; params.put("enabled", enabled); }
        return store.select(sql + " ORDER BY created_at DESC,id LIMIT :limit OFFSET :offset", params).stream()
                .map(row -> view(require(project, (UUID) row.get("id")), false)).toList();
    }
    public Map<String, Object> detail(UUID actor, UUID project, UUID id) {
        csv.authorize(actor, project, "m2.results.read"); return view(require(project, id), true);
    }
    public QualityRule require(UUID project, UUID id) { return rules.find(project, id).orElseThrow(QualityProblem::missing); }
    public RuleVersion current(QualityRule rule) {
        return rules.versions(rule.projectId(), rule.id(), 0, 1).getFirst();
    }

    @Transactional
    public Map<String, Object> create(UUID actor, UUID project, Map<String, Object> body) {
        csv.authorize(actor, project, "m2.rules.manage"); keys(body, "asset_id", "name", "version");
        UUID asset = uuid(body.get("asset_id")); inputs.metadata(project, asset);
        var definition = definition(project, asset, object(body.get("version")));
        QualityRule rule = rules.create(project, asset, text(body.get("name"), 160), definition, actor, clock.instant());
        store.audit(project, actor, "rule.create", rule.id(), clock.instant()); return view(rule, false);
    }

    @Transactional
    public Map<String, Object> patch(UUID actor, UUID project, UUID id, long revision, Map<String, Object> body) {
        csv.authorize(actor, project, "m2.rules.manage"); keys(body, "name", "enabled");
        if (body.isEmpty()) throw new IllegalArgumentException("Indica un cambio.");
        QualityRule rule = require(project, id);
        try {
            var updated = rules.update(project, id, revision, body.containsKey("name") ? text(body.get("name"), 160) : rule.name(),
                    body.containsKey("enabled") ? bool(body.get("enabled")) : rule.enabled());
            store.audit(project, actor, "rule.update", id, clock.instant()); return view(updated, false);
        } catch (ConcurrentModificationException changed) { throw QualityProblem.conflict(); }
    }

    @Transactional
    public Map<String, Object> version(UUID actor, UUID project, UUID id, long revision, Map<String, Object> body) {
        csv.authorize(actor, project, "m2.rules.manage"); QualityRule rule = require(project, id);
        try {
            RuleVersion version = rules.appendVersion(project, id, revision, definition(project, rule.assetId(), body), actor, clock.instant());
            store.audit(project, actor, "rule.version", id, clock.instant()); return versionView(version);
        } catch (ConcurrentModificationException changed) { throw QualityProblem.conflict(); }
    }

    public Map<String, Object> view(QualityRule rule, boolean history) {
        var value = new LinkedHashMap<String, Object>();
        value.put("id", rule.id()); value.put("project_id", rule.projectId()); value.put("asset_id", rule.assetId());
        value.put("name", rule.name()); value.put("enabled", rule.enabled()); value.put("revision", rule.revision());
        value.put("created_at", rule.createdAt()); value.put("current_version", versionView(current(rule)));
        if (history) {
            var versions = new ArrayList<Map<String, Object>>();
            for (int offset = 0; ; offset += 100) {
                var page = rules.versions(rule.projectId(), rule.id(), offset, 100);
                versions.addAll(page.stream().map(this::versionView).toList());
                if (page.size() < 100) break;
            }
            value.put("versions", versions);
        }
        return value;
    }

    public Map<String, Object> versionView(RuleVersion version) {
        var rule = version.definition(); var definition = new LinkedHashMap<String, Object>();
        definition.put("kind", rule.kind()); definition.put("fields", rule.fields()); definition.put("blank_is_missing", rule.blankIsMissing());
        definition.put("minimum", rule.minimum()); definition.put("maximum", rule.maximum()); definition.put("allowed_values", rule.allowedValues());
        definition.put("reference_id", rule.referenceId()); definition.put("reference_version", rule.referenceVersion());
        definition.put("reference_key", rule.referenceKey()); definition.put("reference_field", rule.referenceField());
        definition.put("tolerance", rule.tolerance()); definition.put("max_age_seconds", rule.maxAgeSeconds());
        var result = new LinkedHashMap<String, Object>();
        result.put("id", version.id()); result.put("rule_id", version.ruleId()); result.put("dimension", rule.dimension());
        result.put("definition", definition); result.put("version_number", version.number()); result.put("threshold", rule.threshold());
        result.put("minimum_coverage", rule.minimumCoverage()); result.put("critical", rule.critical());
        result.put("created_at", version.createdAt()); result.put("formula_version", "m2-v1"); return result;
    }

    private QualityEngine.Rule definition(UUID project, UUID asset, Map<String, Object> value) {
        keys(value, "dimension", "definition", "threshold", "minimum_coverage", "critical");
        var definition = object(value.get("definition"));
        keys(definition, "kind", "fields", "blank_is_missing", "minimum", "maximum", "allowed_values", "reference_id",
                "reference_version", "reference_key", "reference_field", "tolerance", "max_age_seconds");
        var fields = strings(definition.get("fields"));
        var types = inputs.types(project, asset);
        if (!types.keySet().containsAll(fields)) throw new IllegalArgumentException("La regla contiene campos ajenos al activo.");
        QualityEngine.Kind kind = QualityEngine.Kind.valueOf(text(definition.get("kind"), 40));
        FieldCompatibility.validate(kind, fields, types);
        if (kind == QualityEngine.Kind.ALLOWED_VALUES && !fields.isEmpty()
                && FieldCompatibility.effective(fields.getFirst(), types) == org.dataanaliticsent.Calidad.Dominio.CsvParser.ColumnType.NUMBER)
            FieldCompatibility.numericValues(strings(definition.get("allowed_values")));
        String reference = optionalText(definition.get("reference_id")), referenceVersion = optionalText(definition.get("reference_version"));
        if (kind == QualityEngine.Kind.REFERENCE_EQUALS || kind == QualityEngine.Kind.FOREIGN_KEY) {
            var ref = csv.require(project, uuid(reference));
            if (!ref.get("metadata_version_id").equals(uuid(referenceVersion))) throw QualityProblem.conflict();
            var refFields = store.strings(ref.get("headers"));
            String localKey = optionalText(definition.get("reference_key"));
            String foreignField = optionalText(definition.get("reference_field"));
            if (!store.strings(csv.require(project, asset).get("headers")).contains(localKey)
                    || !refFields.contains(kind == QualityEngine.Kind.FOREIGN_KEY ? foreignField : localKey)
                    || !refFields.contains(foreignField)) {
                throw new IllegalArgumentException("Revisa los campos de la referencia.");
            }
            var refTypes = csv.ruleTypes(project, ref);
            FieldCompatibility.sameType(localKey, types, kind == QualityEngine.Kind.FOREIGN_KEY ? foreignField : localKey, refTypes);
            if (kind == QualityEngine.Kind.FOREIGN_KEY && !fields.equals(List.of(localKey)))
                throw new IllegalArgumentException("El campo evaluado debe ser la clave local de la referencia.");
            if (kind == QualityEngine.Kind.REFERENCE_EQUALS && fields.size() == 1) {
                FieldCompatibility.sameType(fields.getFirst(), types, foreignField, refTypes);
                var tolerance = decimal(definition.get("tolerance"));
                if (tolerance != null && tolerance.signum() != 0 && FieldCompatibility.effective(fields.getFirst(), types) != org.dataanaliticsent.Calidad.Dominio.CsvParser.ColumnType.NUMBER)
                    throw new IllegalArgumentException("La tolerancia solo se admite al comparar números.");
            }
        }
        return new QualityEngine.Rule(UUID.randomUUID(), QualityEngine.Dimension.valueOf(text(value.get("dimension"), 40)), kind, fields,
                decimal(value.get("threshold")), decimal(value.getOrDefault("minimum_coverage", 100)), bool(value.getOrDefault("critical", false)),
                bool(definition.getOrDefault("blank_is_missing", true)), decimal(definition.get("minimum")), decimal(definition.get("maximum")),
                new LinkedHashSet<>(definition.get("allowed_values") == null ? List.of() : strings(definition.get("allowed_values"))),
                reference, referenceVersion, optionalText(definition.get("reference_key")), optionalText(definition.get("reference_field")),
                decimal(definition.get("tolerance")), definition.get("max_age_seconds") == null ? null : new BigDecimal(definition.get("max_age_seconds").toString()).longValueExact());
    }
    public static void keys(Map<String, ?> body, String... allowed) {
        if (!Set.of(allowed).containsAll(body.keySet())) throw new IllegalArgumentException("La solicitud contiene campos desconocidos.");
    }
    public static UUID uuid(Object value) {
        if (!(value instanceof String text) || !text.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) throw new IllegalArgumentException("Usa un UUID completo en minúsculas.");
        return UUID.fromString(text);
    }
    public static String text(Object value, int max) {
        if (!(value instanceof String text) || text.isBlank() || text.length() > max || text.codePoints().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Revisa los campos obligatorios y su longitud.");
        return text.strip();
    }
    public static String optionalText(Object value) { return value == null ? null : text(value, 160); }
    public static boolean bool(Object value) {
        if (!(value instanceof Boolean flag)) throw new IllegalArgumentException("Indica un valor booleano."); return flag;
    }
    public static BigDecimal decimal(Object value) { return value == null ? null : new BigDecimal(value.toString()); }
    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(Object value) {
        if (!(value instanceof Map<?, ?> map) || map.keySet().stream().anyMatch(key -> !(key instanceof String))) throw new IllegalArgumentException("Se esperaba un objeto.");
        return (Map<String, Object>) map;
    }
    public static List<String> strings(Object value) {
        if (!(value instanceof List<?> list) || list.stream().anyMatch(item -> !(item instanceof String))) throw new IllegalArgumentException("Se esperaba una lista de texto.");
        return list.stream().map(Object::toString).toList();
    }
}
