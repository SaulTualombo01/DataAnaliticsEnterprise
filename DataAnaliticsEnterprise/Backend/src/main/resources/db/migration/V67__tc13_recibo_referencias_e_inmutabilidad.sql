-- TC13 (opción C): referencias físicas de lectura.recibo hacia catálogo (V64) y versionado (V1),
-- y recibos y fichas de captura como evidencia inmutable (pedido de M3, 11/12/2026).

-- La FK compuesta hacia versionado.version_recurso exige el tipo de recurso versionado.
ALTER TABLE lectura.recibo
    ADD COLUMN version_resource_type text NOT NULL DEFAULT 'catalogo.activo'
        CHECK (version_resource_type = 'catalogo.activo');

-- Se crean NOT VALID y se validan después para no bloquear escrituras durante la comprobación.
ALTER TABLE lectura.recibo
    ADD CONSTRAINT recibo_activo_fk FOREIGN KEY (asset_id, source_id, project_id)
        REFERENCES catalogo.activo(id, source_id, project_id) ON DELETE RESTRICT NOT VALID;
ALTER TABLE lectura.recibo
    ADD CONSTRAINT recibo_version_fk FOREIGN KEY (metadata_version_id, project_id, version_resource_type, asset_id)
        REFERENCES versionado.version_recurso(id, project_id, resource_type, resource_id) ON DELETE RESTRICT NOT VALID;
ALTER TABLE lectura.recibo VALIDATE CONSTRAINT recibo_activo_fk;
ALTER TABLE lectura.recibo VALIDATE CONSTRAINT recibo_version_fk;
CREATE INDEX recibo_activo_fk_idx ON lectura.recibo(asset_id, source_id, project_id);
CREATE INDEX recibo_version_fk_idx ON lectura.recibo(metadata_version_id, project_id, version_resource_type, asset_id);

-- V9 ya rechaza UPDATE. Ahora también DELETE: recibos y fichas de captura no se borran.
-- Solo lectura.captura_bloque admite DELETE, para que la retención elimine el contenido
-- y conserve la ficha de lectura.captura como referencia.
CREATE TRIGGER recibo_sin_borrado BEFORE DELETE ON lectura.recibo
    FOR EACH ROW EXECUTE FUNCTION auditoria.rechazar_cambio_historico();
CREATE TRIGGER captura_sin_borrado BEFORE DELETE ON lectura.captura
    FOR EACH ROW EXECUTE FUNCTION auditoria.rechazar_cambio_historico();
