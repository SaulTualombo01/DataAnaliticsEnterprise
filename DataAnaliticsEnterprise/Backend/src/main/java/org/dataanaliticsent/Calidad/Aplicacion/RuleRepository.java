package org.dataanaliticsent.Calidad.Aplicacion;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.dataanaliticsent.Calidad.Dominio.QualityEngine;
import org.dataanaliticsent.Calidad.Dominio.QualityRule;
import org.dataanaliticsent.Calidad.Dominio.RuleVersion;

/** Persistencia interna. El caso de uso valida identidad y permisos antes de invocarla. */
public interface RuleRepository {
    QualityRule create(UUID projectId, UUID assetId, String name, QualityEngine.Rule definition,
                       UUID actorId, Instant createdAt);

    Optional<QualityRule> find(UUID projectId, UUID ruleId);

    List<QualityRule> list(UUID projectId, UUID assetId, int offset, int limit);

    QualityRule update(UUID projectId, UUID ruleId, long expectedRevision, String name, boolean enabled);

    RuleVersion appendVersion(UUID projectId, UUID ruleId, long expectedRevision,
                              QualityEngine.Rule definition, UUID actorId, Instant createdAt);

    List<RuleVersion> versions(UUID projectId, UUID ruleId, int offset, int limit);
}
