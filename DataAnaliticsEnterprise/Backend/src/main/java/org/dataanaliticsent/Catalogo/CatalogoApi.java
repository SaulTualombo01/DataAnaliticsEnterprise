package org.dataanaliticsent.Catalogo;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Contrato Java del catálogo. La identidad se obtiene del servidor, no de sus argumentos. */
public interface CatalogoApi {
    RegistroActivo registrarActivo(AltaActivo solicitud);
    Optional<DetalleActivo> consultarActivo(UUID proyectoId, UUID activoId);
    /**
     * Comprobación de servidor a servidor para otros módulos (p. ej. M3): indica si el activo pertenece al proyecto.
     * No exige permiso M1 ni devuelve metadatos (nombre, origen, campos, estado); cada consumidor aplica
     * su propia autorización antes de usar la respuesta. No usar para decidir acceso a contenido: eso es TC13.
     */
    boolean existeActivo(UUID proyectoId, UUID activoId);
    /**
     * Metadatos técnicos vigentes para otros módulos, de servidor a servidor: no exige permiso M1 ni identidad.
     * Cada consumidor DEBE autorizar al usuario sobre el activo antes de llamar y no exponer la respuesta sin hacerlo.
     * Vacío si el activo no pertenece al proyecto. Incluye activos y campos no vigentes, con su estado.
     * No contiene localizadores de origen, descripciones, credenciales ni contenido; leer contenido es TC13.
     */
    Optional<MetadatosTecnicos> consultarMetadatosTecnicos(UUID proyectoId, UUID activoId);
    List<CampoCatalogo> listarCampos(UUID proyectoId, UUID activoId);

    List<RestriccionCatalogo> listarRestricciones(UUID proyectoId, UUID activoId);

    Optional<PaginaCampos> consultarCamposVersion(UUID proyectoId, UUID activoId, UUID versionId, int page, int pageSize);
    record PaginaCampos(UUID organizationId, UUID projectId, UUID assetId, UUID metadataVersionId,
            int page, int pageSize, List<CampoCatalogo> fields, boolean hasNext) {
        public PaginaCampos { fields = List.copyOf(fields); }
    }

    enum TipoRestriccion { PK, UNIQUE, FK }
    enum ResolucionReferencia { RESOLVED, UNRESOLVED, NOT_ACCESSIBLE }
    record ReferenciaTabla(String namespace, String name) { }
    record MiembroRestriccion(int position, UUID sourceFieldId, String targetFieldName) { }
    record RestriccionCatalogo(UUID id, UUID projectId, UUID assetId, String name, TipoRestriccion kind,
            OrigenEstructura origin, UUID targetAssetId, ReferenciaTabla targetLocator,
            ResolucionReferencia resolution, List<MiembroRestriccion> members) {
        public RestriccionCatalogo { members = List.copyOf(members); }
    }

    enum TipoActivo { TABLE, CSV_DATASET, JSON_COLLECTION, API_COLLECTION }
    enum OrigenEstructura { DECLARED, INFERRED }
    enum EstadoActivo { ACTIVE, MISSING, RETIRED }
    enum TipoLogico { STRING, INTEGER, NUMBER, BOOLEAN, DATE, DATETIME, OBJECT, ARRAY, MIXED, UNKNOWN }
    enum EstadoCampo { ACTIVE, MISSING }

    /** Los campos corresponden a metadataVersionId y van ordenados por posición. */
    record MetadatosTecnicos(UUID organizationId, UUID projectId, UUID assetId, UUID sourceId,
            UUID metadataVersionId, String name, EstadoActivo status, List<CampoTecnico> fields) {
        public MetadatosTecnicos { fields = List.copyOf(fields); }
    }

    record CampoTecnico(UUID id, String name, int position, TipoLogico logicalType, Boolean nullable,
            EstadoCampo status) { }

    /** Solo metadatos técnicos: no acepta actor, IDs nuevos, credenciales ni filas empresariales. */
    record AltaActivo(UUID projectId, UUID sourceId, String name, TipoActivo kind,
            String originNamespace, String originObjectPath, OrigenEstructura structureOrigin,
            List<AltaCampo> fields) {
        public AltaActivo {
            Objects.requireNonNull(projectId); Objects.requireNonNull(sourceId);
            Objects.requireNonNull(kind); Objects.requireNonNull(structureOrigin);
            fields = List.copyOf(fields);
        }
    }

    record AltaCampo(String name, String path, int position, String nativeType,
            TipoLogico logicalType, Boolean nullable) {
        public AltaCampo { Objects.requireNonNull(logicalType); }
    }

    /** Confirmación del alta; no concede por sí misma permiso de consulta. */
    record RegistroActivo(UUID id, UUID projectId, UUID sourceId, UUID metadataVersionId,
            Instant registeredAt, UUID requestId) { }

    record DetalleActivo(UUID id, UUID projectId, UUID sourceId, String name, TipoActivo kind,
            String originNamespace, String originObjectPath, EstadoActivo status,
            OrigenEstructura structureOrigin, String businessDescription, List<String> synonyms,
            UUID metadataVersionId, Instant lastDiscoveryAt, Instant updatedAt, long revision,
            UUID organizationId, List<String> tags) {
        public DetalleActivo { synonyms = List.copyOf(synonyms); tags = List.copyOf(tags); }
    }

    record CampoCatalogo(UUID id, UUID projectId, UUID assetId, String name, String path,
            int position, String nativeType, TipoLogico logicalType, Boolean nullable,
            String businessDescription, List<String> synonyms, EstadoCampo status) {
        public CampoCatalogo { synonyms = List.copyOf(synonyms); }
    }
}
