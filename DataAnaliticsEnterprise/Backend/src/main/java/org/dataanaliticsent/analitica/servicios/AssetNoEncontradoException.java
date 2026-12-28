package org.dataanaliticsent.analitica.servicios;

import java.util.UUID;

/** El activo solicitado no existe o no pertenece al proyecto; no revela existencia en otro proyecto. */
public class AssetNoEncontradoException extends RuntimeException {

    private final UUID projectId;
    private final UUID assetId;

    public AssetNoEncontradoException(UUID projectId, UUID assetId) {
        super("Activo no encontrado en el proyecto");
        this.projectId = projectId;
        this.assetId = assetId;
    }

    public UUID projectId() {
        return projectId;
    }

    public UUID assetId() {
        return assetId;
    }
}
