package org.dataanaliticsent.Calidad.Dominio;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record QualityRule(UUID id, UUID projectId, UUID assetId, String name, boolean enabled,
                          long revision, UUID currentVersionId, UUID createdBy, Instant createdAt) {
    public QualityRule {
        Objects.requireNonNull(id);
        Objects.requireNonNull(projectId);
        Objects.requireNonNull(assetId);
        Objects.requireNonNull(currentVersionId);
        Objects.requireNonNull(createdBy);
        Objects.requireNonNull(createdAt);
        if (name == null || name.isBlank() || name.length() > 160 || revision < 0) {
            throw new IllegalArgumentException("Nombre o revisión de regla inválidos.");
        }
    }
}
