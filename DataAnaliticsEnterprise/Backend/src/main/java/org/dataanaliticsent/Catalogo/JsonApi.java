package org.dataanaliticsent.Catalogo;

import java.io.InputStream;
import java.time.Instant;
import java.util.UUID;

/** Catálogo de metadatos JSON; no expone descarga ni valores de los registros. */
public interface JsonApi {
    record Archivo(UUID id, UUID projectId, long sizeBytes, String sha256, String recordsPointer,
        int fieldCount, int sampledRecords, boolean sampleComplete, Instant createdAt) {}
    record Descubrimiento(UUID executionId, UUID projectId, UUID sourceId, long sourceRevision,
        UUID assetId, UUID metadataVersionId, String outcome, int fieldCount,
        int sampledRecords, boolean sampleComplete, Instant completedAt) {}
    Archivo cargar(UUID projectId, String recordsPointer, InputStream contenido);
    Descubrimiento descubrir(UUID projectId, UUID sourceId, long expectedRevision);
}
