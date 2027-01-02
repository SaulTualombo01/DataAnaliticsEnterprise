package org.dataanaliticsent.Catalogo.internal.dominio;

import java.time.Instant;
import java.util.UUID;

public record VersionCatalogo(UUID id, long number, Instant createdAt) { }
