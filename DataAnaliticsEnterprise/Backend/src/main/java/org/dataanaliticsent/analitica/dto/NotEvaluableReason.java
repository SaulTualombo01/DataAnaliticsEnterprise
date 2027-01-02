package org.dataanaliticsent.analitica.dto;

import com.fasterxml.jackson.annotation.JsonValue;

/** Motivo por el que un KPI no pudo evaluarse. Nunca se presenta como valor numérico ni calidad. */
public enum NotEvaluableReason {
    PARTIAL_INPUT,
    EMPTY_INPUT,
    NO_ROWS_IN_WINDOW,
    DUPLICATE_KEY,
    ANOMALOUS_ROWS_EXCEED_TOLERANCE,
    MISSING_REQUIRED_FIELDS,
    KPI_NOT_IMPLEMENTED;

    @JsonValue
    public String json() {
        return name();
    }
}
