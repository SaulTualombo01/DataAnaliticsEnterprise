package org.dataanaliticsent.Calidad.Dominio;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record RuleVersion(UUID id, UUID ruleId, UUID projectId, long number,
                          QualityEngine.Rule definition, UUID createdBy, Instant createdAt) {
    public RuleVersion {
        Objects.requireNonNull(id);
        Objects.requireNonNull(ruleId);
        Objects.requireNonNull(projectId);
        Objects.requireNonNull(definition);
        Objects.requireNonNull(createdBy);
        Objects.requireNonNull(createdAt);
        if (number < 1 || !id.equals(definition.versionId())) {
            throw new IllegalArgumentException("Versión de regla incoherente.");
        }
    }
}
