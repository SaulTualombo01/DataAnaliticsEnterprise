package org.dataanaliticsent.Catalogo.internal.dominio;

import java.time.Instant;
import java.util.UUID;

/** Manifiesto inmutable; el localizador físico nunca pertenece al dominio ni a HTTP. */
public record ArchivoJson(UUID id, UUID projectId, UUID createdBy, long sizeBytes, String sha256,
        String recordsPointer, int fieldCount, int sampledRecords, boolean sampleComplete, Instant createdAt) {}
