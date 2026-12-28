package org.dataanaliticsent.analitica.dto;

import java.util.List;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record Scope(boolean complete, long rowsEvaluated, String reason,
        long rowsExcluded, List<String> exclusionReasons, Long expectedRows, Double coverageRatio) {
    public Scope {
        exclusionReasons = List.copyOf(exclusionReasons);
    }
}
