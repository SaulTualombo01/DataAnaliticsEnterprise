package org.dataanaliticsent.Catalogo.internal.dominio;

import java.io.InputStream;
import java.time.Instant;
import java.util.UUID;

public interface AlmacenCsv {
    ArchivoCsv guardar(UUID id, UUID projectId, UUID actor, String delimiter, InputStream contenido, Instant now);
    EsquemaCsv analizar(ArchivoCsv archivo);
    void descartar(UUID id);
}
