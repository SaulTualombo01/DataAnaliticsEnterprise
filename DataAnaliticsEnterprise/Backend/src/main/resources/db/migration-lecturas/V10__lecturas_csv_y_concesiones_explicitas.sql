-- TC-12: permisos conocidos sin concesión automática a ningún rol.
INSERT INTO autorizacion.permiso(id,code,description,operation_scope,available,archived_read) VALUES
('cc813d47-2b55-49ba-92f0-8546d1c44c11','tc13.reads.create','Crear lectura acotada de contenido autorizado','PROJECT',true,false),
('cc813d47-2b55-49ba-92f0-8546d1c44c12','tc13.content.read','Recibir contenido empresarial de una lectura autorizada','PROJECT',true,false),
('cc813d47-2b55-49ba-92f0-8546d1c44c13','tc13.reads.receipts.read','Consultar recibos sin contenido empresarial','PROJECT',true,true),
('cc813d47-2b55-49ba-92f0-8546d1c44c14','tc13.captures.create','Conservar captura: capacidad futura deshabilitada','PROJECT',false,false),
('cc813d47-2b55-49ba-92f0-8546d1c44c15','tc13.captures.content.read','Recuperar captura: capacidad futura deshabilitada','PROJECT',false,true);

ALTER TABLE catalogo.activo ADD CONSTRAINT activo_source_project_uniq UNIQUE(id,source_id,project_id);
CREATE TABLE autorizacion.concesion_contenido (
    id uuid PRIMARY KEY,
    role_assignment_id uuid NOT NULL,
    project_id uuid NOT NULL,
    permission_code text NOT NULL REFERENCES autorizacion.permiso(code) ON DELETE RESTRICT
        CHECK(permission_code IN ('tc13.reads.create','tc13.content.read','tc13.reads.receipts.read')),
    resource_scope text NOT NULL CHECK(resource_scope IN ('SOURCE','ASSET')),
    source_id uuid NOT NULL,
    asset_id uuid,
    assigned_by uuid NOT NULL REFERENCES identidad.usuario(id) ON DELETE RESTRICT,
    assigned_at timestamptz NOT NULL,
    status text NOT NULL DEFAULT 'active' CHECK(status IN ('active','revoked')),
    revoked_by uuid REFERENCES identidad.usuario(id) ON DELETE RESTRICT,
    revoked_at timestamptz,
    FOREIGN KEY(role_assignment_id,project_id) REFERENCES autorizacion.asignacion_rol(id,project_id) ON DELETE RESTRICT,
    FOREIGN KEY(source_id,project_id) REFERENCES catalogo.fuente(id,project_id) ON DELETE RESTRICT,
    FOREIGN KEY(asset_id,source_id,project_id) REFERENCES catalogo.activo(id,source_id,project_id) ON DELETE RESTRICT,
    CHECK((resource_scope='SOURCE' AND asset_id IS NULL) OR (resource_scope='ASSET' AND asset_id IS NOT NULL)),
    CHECK((status='active' AND revoked_at IS NULL AND revoked_by IS NULL) OR (status='revoked' AND revoked_at IS NOT NULL AND revoked_by IS NOT NULL))
);
CREATE UNIQUE INDEX concesion_contenido_activa_uniq ON autorizacion.concesion_contenido(role_assignment_id,permission_code,resource_scope,source_id,asset_id) NULLS NOT DISTINCT WHERE status='active';
CREATE INDEX concesion_contenido_assignment_idx ON autorizacion.concesion_contenido(role_assignment_id,project_id);
CREATE INDEX concesion_contenido_source_idx ON autorizacion.concesion_contenido(source_id,project_id);
CREATE INDEX concesion_contenido_asset_idx ON autorizacion.concesion_contenido(asset_id,source_id,project_id);
CREATE INDEX concesion_contenido_permission_idx ON autorizacion.concesion_contenido(permission_code);
CREATE INDEX concesion_contenido_actor_idx ON autorizacion.concesion_contenido(assigned_by);
CREATE INDEX concesion_contenido_revoker_idx ON autorizacion.concesion_contenido(revoked_by);
CREATE FUNCTION autorizacion.proteger_concesion_contenido() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='DELETE' OR OLD.status<>'active' OR NEW.status<>'revoked'
       OR (to_jsonb(NEW)-ARRAY['status','revoked_at','revoked_by']) IS DISTINCT FROM (to_jsonb(OLD)-ARRAY['status','revoked_at','revoked_by']) THEN
        RAISE EXCEPTION 'La concesion conserva su historial' USING ERRCODE='23000';
    END IF;
    RETURN NEW;
END; $$;
CREATE TRIGGER concesion_contenido_historial BEFORE UPDATE OR DELETE ON autorizacion.concesion_contenido
    FOR EACH ROW EXECUTE FUNCTION autorizacion.proteger_concesion_contenido();

CREATE SCHEMA lecturas;
CREATE TABLE lecturas.recibo (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL,
    source_id uuid NOT NULL,
    asset_id uuid NOT NULL,
    metadata_version_id uuid NOT NULL,
    version_resource_type text NOT NULL DEFAULT 'catalogo.activo' CHECK(version_resource_type='catalogo.activo'),
    requested_by uuid NOT NULL REFERENCES identidad.usuario(id) ON DELETE RESTRICT,
    request_id uuid NOT NULL,
    created_at timestamptz NOT NULL,
    receipt jsonb NOT NULL CHECK(jsonb_typeof(receipt)='object' AND NOT (receipt ?| ARRAY['records','rows','values','password'])),
    FOREIGN KEY(asset_id,source_id,project_id) REFERENCES catalogo.activo(id,source_id,project_id) ON DELETE RESTRICT,
    FOREIGN KEY(metadata_version_id,project_id,version_resource_type,asset_id) REFERENCES versionado.version_recurso(id,project_id,resource_type,resource_id) ON DELETE RESTRICT,
    UNIQUE(id,project_id)
);
CREATE INDEX recibo_project_idx ON lecturas.recibo(project_id);
CREATE INDEX recibo_asset_idx ON lecturas.recibo(asset_id,source_id,project_id);
CREATE INDEX recibo_version_idx ON lecturas.recibo(metadata_version_id,project_id,version_resource_type,asset_id);
CREATE INDEX recibo_actor_idx ON lecturas.recibo(requested_by);
CREATE INDEX recibo_request_idx ON lecturas.recibo(request_id);
CREATE TRIGGER recibo_lectura_inmutable BEFORE UPDATE OR DELETE ON lecturas.recibo
    FOR EACH ROW EXECUTE FUNCTION auditoria.rechazar_cambio_historico();
