package org.dataanaliticsent.analitica.servicios;

import java.util.List;
import java.util.UUID;

/**
 * Puerto de solo lectura para los metadatos t\u00e9cnicos de un activo de cat\u00e1logo.
 * Es un acceso servidor-servidor: no exige permisos M1 ({@code m1.assets.read} / {@code m1.dictionary.read})
 * y no revela existencia fuera del proyecto; cada consumidor aplica su propia autorizaci\u00f3n antes de usarlo.
 */
public interface MetadatosActivoPort {

    /** Metadatos t\u00e9cnicos del activo y sus campos, aislados por {@code project_id} y {@code asset_id}. */
    MetadatosActivo obtener(UUID projectId, UUID assetId);

    record MetadatosActivo(UUID sourceId, UUID metadataVersionId, List<CampoActivo> campos) {

        public MetadatosActivo {
            campos = List.copyOf(campos);
        }
    }

    record CampoActivo(UUID id, String name, String status) {
    }
}
