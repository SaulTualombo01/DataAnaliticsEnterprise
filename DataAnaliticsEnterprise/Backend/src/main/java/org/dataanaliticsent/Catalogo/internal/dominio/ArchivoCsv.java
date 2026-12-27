package org.dataanaliticsent.Catalogo.internal.dominio;

import java.time.Instant;
import java.util.UUID;

/** Manifiesto inmutable; el localizador físico nunca pertenece al dominio ni a HTTP. */
public record ArchivoCsv(UUID id, UUID projectId, UUID createdBy, long sizeBytes, String sha256,
        String delimiter, int columnCount, int sampledRows, boolean sampleComplete, Instant createdAt) {}
