package org.dataanaliticsent.analitica.servicios;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Adaptador de solo lectura de {@link MetadatosActivoPort} sobre {@code catalogo.activo} y
 * {@code catalogo.campo}. Consulta s\u00f3lo metadatos t\u00e9cnicos (sin filas empresariales), aislados
 * por {@code project_id} y {@code asset_id}, sin exigir permisos M1.
 */
@Component
public class JdbcMetadatosActivoAdapter implements MetadatosActivoPort {

    private final JdbcClient jdbc;

    public JdbcMetadatosActivoAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public MetadatosActivo obtener(UUID projectId, UUID assetId) {
        var activo = jdbc.sql("""
                SELECT source_id, current_metadata_version_id
                FROM catalogo.activo
                WHERE project_id = :project AND id = :asset
                """)
                .param("project", projectId)
                .param("asset", assetId)
                .query((rs, row) -> new Object[]{
                        rs.getObject("source_id", UUID.class),
                        rs.getObject("current_metadata_version_id", UUID.class)
                })
                .optional();

        if (activo.isEmpty()) {
            throw new AssetNoEncontradoException(projectId, assetId);
        }

        Object[] fila = activo.get();
        UUID sourceId = (UUID) fila[0];
        UUID metadataVersionId = (UUID) fila[1];

        List<CampoActivo> campos = jdbc.sql("""
                SELECT id, name, status
                FROM catalogo.campo
                WHERE project_id = :project AND asset_id = :asset
                ORDER BY position, id
                """)
                .param("project", projectId)
                .param("asset", assetId)
                .query((rs, row) -> new CampoActivo(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("status")))
                .list();

        return new MetadatosActivo(sourceId, metadataVersionId, campos);
    }
}
