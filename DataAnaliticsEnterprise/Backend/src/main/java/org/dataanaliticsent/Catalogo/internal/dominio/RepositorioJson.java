package org.dataanaliticsent.Catalogo.internal.dominio;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RepositorioJson {
    Optional<ArchivoJson> archivo(UUID projectId, UUID fileId);
    void registrar(ArchivoJson archivo);
    Optional<EstadoCatalogo> coleccion(UUID projectId, UUID sourceId);
    void completar(FuenteDatos fuente, EstadoCatalogo estado, ArchivoJson archivo, EsquemaJson esquema,
        UUID actor, UUID executionId, UUID requestId, Instant now, boolean created);
}
