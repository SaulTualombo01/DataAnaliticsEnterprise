package org.dataanaliticsent.Catalogo;

import java.io.InputStream;
import java.time.Instant;
import java.util.UUID;

/** Catálogo de metadatos CSV; no expone descarga ni contenido de filas. */
public interface CsvApi {
    record Archivo(UUID id, UUID projectId, long sizeBytes, String sha256, String encoding,
        String delimiter, int columnCount, int sampledRows, boolean sampleComplete, Instant createdAt) {}
    record Descubrimiento(UUID executionId, UUID projectId, UUID sourceId, long sourceRevision,
        UUID assetId, UUID metadataVersionId, String outcome, int fieldCount,
        int sampledRows, boolean sampleComplete, Instant completedAt) {}
    Archivo cargar(UUID projectId, String delimiter, InputStream contenido);
    Descubrimiento descubrir(UUID projectId, UUID sourceId, long expectedRevision);
}
