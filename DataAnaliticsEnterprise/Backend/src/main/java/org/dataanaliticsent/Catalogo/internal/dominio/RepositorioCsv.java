package org.dataanaliticsent.Catalogo.internal.dominio;

import java.util.Optional;
import java.util.UUID;

public interface RepositorioCsv {
    Optional<ArchivoCsv> archivo(UUID projectId, UUID fileId);
    void registrar(ArchivoCsv archivo);
    Optional<EstadoCatalogo> dataset(UUID projectId, UUID sourceId);
    void completar(FuenteDatos fuente, EstadoCatalogo estado, ArchivoCsv archivo, EsquemaCsv esquema,
        UUID actor, UUID executionId, UUID requestId, java.time.Instant now, boolean created);
}
