package org.dataanaliticsent.Catalogo;

import java.util.Objects;
import java.util.UUID;

/** Descubrimiento síncrono de la base MySQL configurada en la fuente; no recibe esquemas, SQL ni credenciales. */
public interface DescubrimientoMysqlApi {
    DescubrimientoPostgresApi.Resultado descubrirMysql(Solicitud solicitud);

    record Solicitud(UUID projectId, UUID sourceId, long expectedRevision) {
        public Solicitud {
            Objects.requireNonNull(projectId); Objects.requireNonNull(sourceId);
            if (expectedRevision < 0) throw new IllegalArgumentException("Revisión inválida");
        }
    }
}
