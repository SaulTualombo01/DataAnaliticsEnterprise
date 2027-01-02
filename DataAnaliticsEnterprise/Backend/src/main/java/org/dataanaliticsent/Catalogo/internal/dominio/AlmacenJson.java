package org.dataanaliticsent.Catalogo.internal.dominio;

import java.io.InputStream;
import java.time.Instant;
import java.util.UUID;

public interface AlmacenJson {
    ArchivoJson guardar(UUID id, UUID projectId, UUID actor, String recordsPointer, InputStream contenido, Instant now);
    EsquemaJson analizar(ArchivoJson archivo);
    void descartar(UUID id);
}
