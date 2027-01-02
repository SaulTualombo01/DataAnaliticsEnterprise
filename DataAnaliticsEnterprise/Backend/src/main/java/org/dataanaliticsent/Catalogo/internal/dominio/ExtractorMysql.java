package org.dataanaliticsent.Catalogo.internal.dominio;

import java.util.List;

/** Metadatos de la base MySQL configurada en la fuente; el alcance es siempre esa base. */
public interface ExtractorMysql {
    List<ExtractorPostgres.Tabla> extraer(FuenteDatos fuente);
}
