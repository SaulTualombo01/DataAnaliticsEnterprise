-- Archivos de origen M1; no son capturas TC13 ni versiones de datos empresariales.
CREATE TABLE catalogo.archivo_csv (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES contexto.proyecto(id) ON DELETE RESTRICT,
    created_by uuid NOT NULL REFERENCES identidad.usuario(id) ON DELETE RESTRICT,
    size_bytes bigint NOT NULL CHECK(size_bytes BETWEEN 1 AND 10485760),
    sha256 text NOT NULL CHECK(sha256 ~ '^[0-9a-f]{64}$'),
    delimiter text NOT NULL CHECK(delimiter IN (',',';',E'\t','|')),
    column_count integer NOT NULL CHECK(column_count BETWEEN 1 AND 256),
    sampled_rows integer NOT NULL CHECK(sampled_rows BETWEEN 0 AND 1000),
    sample_complete boolean NOT NULL,
    created_at timestamptz NOT NULL,
    UNIQUE(id,project_id)
);
CREATE INDEX archivo_csv_project_idx ON catalogo.archivo_csv(project_id);
CREATE INDEX archivo_csv_actor_idx ON catalogo.archivo_csv(created_by);
CREATE TRIGGER archivo_csv_inmutable BEFORE UPDATE OR DELETE ON catalogo.archivo_csv
    FOR EACH ROW EXECUTE FUNCTION auditoria.rechazar_cambio_historico();
