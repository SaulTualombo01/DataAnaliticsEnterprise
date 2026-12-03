package org.dataanaliticsent.Calidad.Infraestructura;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** SQL de negocio acotado por proyecto. Los nombres de tabla proceden exclusivamente de este enum. */
@Repository
public class QualityStore {
    public enum Table { CSV_INPUTS, EVALUATIONS, INCIDENTS }
    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    public QualityStore(JdbcClient jdbc, ObjectMapper mapper) { this.jdbc = jdbc; this.mapper = mapper; }
    public String json(Object value) { return mapper.writeValueAsString(value); }
    @SuppressWarnings("unchecked")
    public Map<String, Object> object(Object value) {
        if (value instanceof Map<?, ?> map) return (Map<String, Object>) map;
        return mapper.readValue(value.toString(), new TypeReference<>() {});
    }
    public List<Map<String, Object>> objects(Object value) { return mapper.readValue(value.toString(), new TypeReference<>() {}); }
    public <T> T decode(Object value, Class<T> type) { return mapper.readValue(value.toString(), type); }
    public List<String> strings(Object value) { return mapper.readValue(value.toString(), new TypeReference<>() {}); }

    public List<Map<String, Object>> select(String sql, Map<String, ?> parameters) {
        return jdbc.sql(sql).params(parameters).query((row, number) -> {
            var result = new LinkedHashMap<String, Object>();
            var meta = row.getMetaData();
            for (int index = 1; index <= meta.getColumnCount(); index++) {
                Object value = row.getObject(index);
                result.put(meta.getColumnLabel(index), value instanceof Timestamp timestamp ? timestamp.toInstant() : value);
            }
            return (Map<String, Object>) result;
        }).list();
    }

    public Map<String, Object> find(Table table, UUID project, UUID id) {
        var rows = select("SELECT * FROM m2." + table.name().toLowerCase(java.util.Locale.ROOT)
                + " WHERE project_id=:project AND id=:id", Map.of("project", project, "id", id));
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public int execute(String sql, Map<String, ?> parameters) {
        var bound = new LinkedHashMap<String, Object>();
        parameters.forEach((key, value) -> bound.put(key, value instanceof Instant time ? Timestamp.from(time) : value));
        return jdbc.sql(sql).params(bound).update();
    }

    public List<Map<String, Object>> list(Table table, UUID project, List<UUID> assets,
                                          Map<String, String> filters, int offset, int limit) {
        if (assets.isEmpty()) return List.of();
        var params = new LinkedHashMap<String, Object>(Map.of("project", project, "assets", assets, "offset", offset, "limit", limit));
        StringBuilder sql = new StringBuilder("SELECT * FROM m2.").append(table.name().toLowerCase(java.util.Locale.ROOT))
                .append(" WHERE project_id=:project AND ").append(table == Table.CSV_INPUTS ? "id" : "asset_id").append(" IN (:assets)");
        List<String> columns = table == Table.EVALUATIONS ? List.of("asset_id", "state")
                : table == Table.INCIDENTS ? List.of("asset_id", "evaluation_id", "status", "severity", "dimension") : List.of();
        for (String key : columns) {
            if (filters.containsKey(key) && !filters.get(key).isBlank()) {
                if (key.endsWith("_id")) params.put(key, UUID.fromString(filters.get(key)));
                else params.put(key, filters.get(key));
                sql.append(" AND ").append(key).append("=:").append(key);
            }
        }
        if (table == Table.INCIDENTS && filters.containsKey("q") && !filters.get("q").isBlank()) {
            sql.append(" AND (strpos(lower(rule_name),lower(:search))>0 OR strpos(lower(field_name),lower(:search))>0 OR row_number::text=:search)");
            params.put("search", filters.get("q"));
        }
        if (table == Table.EVALUATIONS) {
            var dates = org.dataanaliticsent.Calidad.Dominio.EvaluationDates.range(filters.get("date_from"), filters.get("date_to"));
            if (dates.from() != null) { sql.append(" AND submitted_at>=:date_from"); params.put("date_from", Timestamp.from(dates.from())); }
            if (dates.until() != null) { sql.append(" AND submitted_at<:date_until"); params.put("date_until", Timestamp.from(dates.until())); }
        }
        sql.append(" ORDER BY ").append(table == Table.CSV_INPUTS ? "acquired_at" : table == Table.EVALUATIONS ? "submitted_at" : "created_at")
                .append(" DESC,id DESC LIMIT :limit OFFSET :offset");
        return select(sql.toString(), params);
    }

    public void audit(UUID project, UUID actor, String action, UUID resource, Instant at) {
        execute("INSERT INTO m2.audit_events(id,project_id,actor_id,action,resource_id,created_at) VALUES(:id,:project,:actor,:action,:resource,:at)",
                Map.of("id", UUID.randomUUID(), "project", project, "actor", actor, "action", action, "resource", resource, "at", at));
    }

    /** Solo mantenimiento interno: descubre proyectos, sin entregar registros de negocio a consumidores. */
    public List<UUID> maintenanceProjects() {
        return jdbc.sql("SELECT project_id FROM m2.csv_inputs UNION SELECT project_id FROM m2.evaluations").query(UUID.class).list();
    }
}
