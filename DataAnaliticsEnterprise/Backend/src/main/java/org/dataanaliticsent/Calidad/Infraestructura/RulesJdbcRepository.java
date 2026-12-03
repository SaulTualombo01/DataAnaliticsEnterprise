package org.dataanaliticsent.Calidad.Infraestructura;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.dataanaliticsent.Calidad.Aplicacion.RuleRepository;
import org.dataanaliticsent.Calidad.Dominio.QualityEngine;
import org.dataanaliticsent.Calidad.Dominio.QualityRule;
import org.dataanaliticsent.Calidad.Dominio.RuleVersion;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Repository
public class RulesJdbcRepository implements RuleRepository {
    private final JdbcClient jdbc;
    private final ObjectMapper mapper;

    public RulesJdbcRepository(JdbcClient jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    @Transactional
    public QualityRule create(UUID projectId, UUID assetId, String name, QualityEngine.Rule definition,
                              UUID actorId, Instant createdAt) {
        UUID ruleId = UUID.randomUUID();
        var rule = new QualityRule(ruleId, projectId, assetId, name, true, 0,
                definition.versionId(), actorId, createdAt);
        var version = new RuleVersion(definition.versionId(), ruleId, projectId, 1,
                definition, actorId, createdAt);
        jdbc.sql("""
                INSERT INTO m2.quality_rules
                    (id, project_id, asset_id, name, current_version_id, created_by, created_at)
                VALUES (:id, :project, :asset, :name, :version, :actor, :created)
                """).param("id", ruleId).param("project", projectId).param("asset", assetId)
                .param("name", name).param("version", definition.versionId())
                .param("actor", actorId).param("created", Timestamp.from(createdAt)).update();
        insertVersion(version);
        return rule;
    }

    @Override
    public Optional<QualityRule> find(UUID projectId, UUID ruleId) {
        return jdbc.sql("SELECT * FROM m2.quality_rules WHERE project_id=:project AND id=:id")
                .param("project", projectId).param("id", ruleId)
                .query((row, index) -> mapRule(row)).optional();
    }

    @Override
    public List<QualityRule> list(UUID projectId, UUID assetId, int offset, int limit) {
        validatePage(offset, limit);
        return jdbc.sql("""
                SELECT * FROM m2.quality_rules
                WHERE project_id=:project AND asset_id=:asset
                ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset
                """).param("project", projectId).param("asset", assetId)
                .param("limit", limit).param("offset", offset)
                .query((row, index) -> mapRule(row)).list();
    }

    @Override
    @Transactional
    public QualityRule update(UUID projectId, UUID ruleId, long expectedRevision, String name, boolean enabled) {
        return jdbc.sql("""
                UPDATE m2.quality_rules SET name=:name, enabled=:enabled, revision=revision+1
                WHERE project_id=:project AND id=:id AND revision=:revision
                RETURNING *
                """).param("name", name).param("enabled", enabled)
                .param("project", projectId).param("id", ruleId).param("revision", expectedRevision)
                .query((row, index) -> mapRule(row)).optional()
                .orElseThrow(RulesJdbcRepository::conflict);
    }

    @Override
    @Transactional
    public RuleVersion appendVersion(UUID projectId, UUID ruleId, long expectedRevision,
                                     QualityEngine.Rule definition, UUID actorId, Instant createdAt) {
        QualityRule rule = jdbc.sql("""
                SELECT * FROM m2.quality_rules WHERE project_id=:project AND id=:id FOR UPDATE
                """).param("project", projectId).param("id", ruleId)
                .query((row, index) -> mapRule(row)).optional().orElseThrow(RulesJdbcRepository::conflict);
        if (rule.revision() != expectedRevision) {
            throw conflict();
        }
        long current = jdbc.sql("""
                SELECT version_number FROM m2.rule_versions
                WHERE project_id=:project AND rule_id=:rule AND id=:version
                """).param("project", projectId).param("rule", ruleId)
                .param("version", rule.currentVersionId()).query(Long.class).single();
        var version = new RuleVersion(definition.versionId(), ruleId, projectId,
                Math.addExact(current, 1), definition, actorId, createdAt);
        insertVersion(version);
        int updated = jdbc.sql("""
                UPDATE m2.quality_rules SET current_version_id=:version, revision=revision+1
                WHERE project_id=:project AND id=:rule AND revision=:revision
                """).param("version", version.id()).param("project", projectId)
                .param("rule", ruleId).param("revision", expectedRevision).update();
        if (updated != 1) {
            throw conflict();
        }
        return version;
    }

    @Override
    public List<RuleVersion> versions(UUID projectId, UUID ruleId, int offset, int limit) {
        validatePage(offset, limit);
        return jdbc.sql("""
                SELECT * FROM m2.rule_versions WHERE project_id=:project AND rule_id=:rule
                ORDER BY version_number DESC LIMIT :limit OFFSET :offset
                """).param("project", projectId).param("rule", ruleId)
                .param("limit", limit).param("offset", offset).query((row, index) -> mapVersion(row)).list();
    }

    private void insertVersion(RuleVersion version) {
        jdbc.sql("""
                INSERT INTO m2.rule_versions
                    (id, project_id, rule_id, version_number, definition, created_by, created_at)
                VALUES (:id, :project, :rule, :number, CAST(:definition AS jsonb), :actor, :created)
                """).param("id", version.id()).param("project", version.projectId())
                .param("rule", version.ruleId()).param("number", version.number())
                .param("definition", mapper.writeValueAsString(version.definition()))
                .param("actor", version.createdBy()).param("created", Timestamp.from(version.createdAt())).update();
    }

    private QualityRule mapRule(ResultSet row) throws SQLException {
        return new QualityRule(row.getObject("id", UUID.class), row.getObject("project_id", UUID.class),
                row.getObject("asset_id", UUID.class), row.getString("name"), row.getBoolean("enabled"),
                row.getLong("revision"), row.getObject("current_version_id", UUID.class),
                row.getObject("created_by", UUID.class), row.getTimestamp("created_at").toInstant());
    }

    private RuleVersion mapVersion(ResultSet row) throws SQLException {
        return new RuleVersion(row.getObject("id", UUID.class), row.getObject("rule_id", UUID.class),
                row.getObject("project_id", UUID.class), row.getLong("version_number"),
                mapper.readValue(row.getString("definition"), QualityEngine.Rule.class),
                row.getObject("created_by", UUID.class), row.getTimestamp("created_at").toInstant());
    }

    private static void validatePage(int offset, int limit) {
        if (offset < 0 || limit < 1 || limit > 100) {
            throw new IllegalArgumentException("La página admite entre 1 y 100 registros.");
        }
    }

    private static ConcurrentModificationException conflict() {
        return new ConcurrentModificationException("La regla cambió o dejó de estar disponible.");
    }
}
