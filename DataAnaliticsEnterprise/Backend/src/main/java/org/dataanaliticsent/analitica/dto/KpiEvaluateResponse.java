package org.dataanaliticsent.analitica.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record KpiEvaluateResponse(
        UUID evaluationId,
        UUID readId,
        UUID sourceId,
        UUID metadataVersionId,
        UUID assetId,
        ExecutionState executionState,
        Scope scope,
        OffsetDateTime evaluatedAt,
        List<KpiResult> results) {
}
