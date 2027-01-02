package org.dataanaliticsent.Catalogo;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Descubrimiento síncrono y acotado de metadatos; no recibe URLs ni contraseñas. */
public interface DescubrimientoPostgresApi {
    Resultado descubrir(Solicitud solicitud);

    record Solicitud(UUID projectId, UUID sourceId, List<String> schemas, Long expectedRevision) {
        public Solicitud(UUID projectId,UUID sourceId,List<String> schemas){this(projectId,sourceId,schemas,null);}
        public Solicitud {
            Objects.requireNonNull(projectId); Objects.requireNonNull(sourceId);
            schemas = List.copyOf(schemas);
            if(expectedRevision!=null&&expectedRevision<0)throw new IllegalArgumentException("Revisión inválida");
        }
    }
    /** Efecto del descubrimiento sobre cada activo: los IDs de activos y campos ya catalogados se conservan. */
    enum Cambio { CREATED, CHANGED, UNCHANGED }

    record Resultado(UUID requestId, UUID projectId, UUID sourceId, Instant completedAt,
            List<TablaRegistrada> tables, UUID executionId, List<TablaAusente> missingTables) {
        public Resultado(UUID requestId, UUID projectId, UUID sourceId, Instant completedAt, List<TablaRegistrada> tables) {
            this(requestId,projectId,sourceId,completedAt,tables,null,List.of());
        }
        public Resultado {
            tables = List.copyOf(tables);
            missingTables = missingTables == null ? List.of() : List.copyOf(missingTables);
        }
    }
    record TablaRegistrada(UUID assetId, UUID metadataVersionId, String namespace, String name,
            int columnCount, int constraintCount, Cambio outcome) {
        public TablaRegistrada(UUID assetId, UUID metadataVersionId, String namespace, String name, int columnCount, int constraintCount) {
            this(assetId,metadataVersionId,namespace,name,columnCount,constraintCount,Cambio.CREATED);
        }
        public TablaRegistrada { Objects.requireNonNull(outcome); }
    }
    /** Activo catalogado del alcance descubierto que ya no aparece en el origen: queda en estado missing, no se borra. */
    record TablaAusente(UUID assetId, UUID metadataVersionId, String namespace, String name) { }
}
