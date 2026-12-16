package org.dataanaliticsent.Catalogo.internal.dominio;

import java.io.InputStream;
import java.time.Instant;
import java.util.UUID;

public interface AlmacenCsv {
    ArchivoCsv guardar(UUID id, UUID projectId, UUID actor, String delimiter, InputStream contenido, Instant now);
    EsquemaCsv analizar(ArchivoCsv archivo);
    <T> T conContenido(ArchivoCsv archivo,long deadlineNanos,java.util.function.Function<java.io.Reader,T> operacion);
    class Caducada extends RuntimeException {public Caducada(){super("Presupuesto de lectura agotado");}}
    void descartar(UUID id);
}
