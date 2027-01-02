-- M1-10: archivos JSON de origen del catálogo; no son capturas TC13 ni guardan valores de registros.
CREATE TABLE catalogo.archivo_json (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES contexto.proyecto(id) ON DELETE RESTRICT,
    created_by uuid NOT NULL REFERENCES identidad.usuario(id) ON DELETE RESTRICT,
    size_bytes bigint NOT NULL CHECK(size_bytes BETWEEN 1 AND 10485760),
    sha256 text NOT NULL CHECK(sha256 ~ '^[0-9a-f]{64}$'),
    records_pointer text NOT NULL CHECK(length(records_pointer)<=500 AND (records_pointer='' OR records_pointer LIKE '/%')),
    field_count integer NOT NULL CHECK(field_count BETWEEN 1 AND 256),
    sampled_records integer NOT NULL CHECK(sampled_records BETWEEN 1 AND 1000),
    sample_complete boolean NOT NULL,
    created_at timestamptz NOT NULL,
    UNIQUE(id,project_id)
);
CREATE INDEX archivo_json_project_idx ON catalogo.archivo_json(project_id);
CREATE INDEX archivo_json_actor_idx ON catalogo.archivo_json(created_by);
CREATE TRIGGER archivo_json_inmutable BEFORE UPDATE OR DELETE ON catalogo.archivo_json
    FOR EACH ROW EXECUTE FUNCTION auditoria.rechazar_cambio_historico();
