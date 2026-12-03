CREATE TABLE m2.csv_inputs (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES contexto.proyecto(id),
    source_id uuid NOT NULL,
    metadata_version_id uuid NOT NULL,
    input_ref_id uuid NOT NULL,
    name text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 160),
    filename text NOT NULL,
    content_hash text NOT NULL,
    types_hash text NOT NULL,
    column_types jsonb NOT NULL,
    headers jsonb NOT NULL,
    row_count integer NOT NULL CHECK (row_count BETWEEN 0 AND 10000),
    byte_count integer NOT NULL CHECK (byte_count BETWEEN 1 AND 10485760),
    separator text NOT NULL,
    acquired_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    data_ciphertext text,
    active boolean NOT NULL DEFAULT true,
    created_by uuid NOT NULL REFERENCES identidad.usuario(id),
    UNIQUE (id,project_id),
    CHECK (expires_at > acquired_at)
);
CREATE UNIQUE INDEX csv_inputs_active_hash_idx ON m2.csv_inputs(project_id,content_hash,types_hash) WHERE active;
CREATE INDEX csv_inputs_project_time_idx ON m2.csv_inputs(project_id,acquired_at DESC,id);

CREATE TABLE m2.evaluations (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL,
    asset_id uuid NOT NULL,
    actor_id uuid NOT NULL REFERENCES identidad.usuario(id),
    idempotency_key uuid NOT NULL,
    request_hash text NOT NULL,
    selected_versions jsonb NOT NULL,
    state text NOT NULL CHECK (state IN ('QUEUED','RUNNING','COMPLETED','FAILED')),
    quality_outcome text NOT NULL DEFAULT 'NOT_ASSESSED',
    report jsonb NOT NULL DEFAULT '[]',
    rule_versions jsonb NOT NULL,
    submitted_at timestamptz NOT NULL,
    started_at timestamptz,
    finished_at timestamptz,
    failure_code text,
    revision bigint NOT NULL DEFAULT 0,
    FOREIGN KEY(asset_id,project_id) REFERENCES m2.csv_inputs(id,project_id),
    UNIQUE(id,project_id),
    UNIQUE(project_id,actor_id,idempotency_key)
);
CREATE INDEX evaluations_project_asset_time_idx ON m2.evaluations(project_id,asset_id,submitted_at DESC,id DESC);
CREATE INDEX evaluations_pending_idx ON m2.evaluations(project_id,state) WHERE state IN ('QUEUED','RUNNING');

CREATE TABLE m2.incidents (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL,
    asset_id uuid NOT NULL,
    evaluation_id uuid NOT NULL,
    rule_version_id uuid NOT NULL,
    rule_name text NOT NULL,
    dimension text NOT NULL,
    field_name text NOT NULL,
    row_number bigint NOT NULL,
    problem_code text NOT NULL,
    status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','IN_PROGRESS','RESOLVED','DISMISSED')),
    severity text NOT NULL CHECK (severity IN ('LOW','MEDIUM','HIGH','CRITICAL')),
    revision bigint NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL,
    FOREIGN KEY(evaluation_id,project_id) REFERENCES m2.evaluations(id,project_id) ON DELETE CASCADE,
    FOREIGN KEY(asset_id,project_id) REFERENCES m2.csv_inputs(id,project_id),
    UNIQUE(id,project_id)
);
CREATE INDEX incidents_project_filters_idx ON m2.incidents(project_id,asset_id,status,created_at DESC,id DESC);
CREATE TABLE m2.incident_events (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL,
    incident_id uuid NOT NULL,
    actor_id uuid NOT NULL REFERENCES identidad.usuario(id),
    from_status text NOT NULL,
    to_status text NOT NULL,
    comment_ciphertext text,
    created_at timestamptz NOT NULL,
    FOREIGN KEY(incident_id,project_id) REFERENCES m2.incidents(id,project_id) ON DELETE CASCADE
);
CREATE INDEX incident_events_project_incident_idx ON m2.incident_events(project_id,incident_id,created_at,id);
CREATE TABLE m2.audit_events (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES contexto.proyecto(id),
    actor_id uuid NOT NULL REFERENCES identidad.usuario(id),
    action text NOT NULL,
    resource_id uuid NOT NULL,
    created_at timestamptz NOT NULL
);
CREATE INDEX quality_audit_project_time_idx ON m2.audit_events(project_id,created_at DESC,id);

INSERT INTO autorizacion.permiso(id,code,description,operation_scope,available,archived_read) VALUES
('60610000-0000-4000-8000-000000000001','m2.results.read','Consultar reglas e indicadores de calidad','PROJECT',true,true),
('60610000-0000-4000-8000-000000000002','m2.rules.manage','Crear y versionar reglas de calidad','PROJECT',true,false),
('60610000-0000-4000-8000-000000000003','m2.inputs.upload','Subir CSV para calidad','PROJECT',true,false),
('60610000-0000-4000-8000-000000000004','m2.evaluations.execute','Solicitar evaluaciones de calidad','PROJECT',true,false),
('60610000-0000-4000-8000-000000000005','m2.incidents.manage','Consultar y registrar seguimiento de incidencias','PROJECT',true,false),
('60610000-0000-4000-8000-000000000006','m2.evidence.read','Consultar evidencia confidencial de calidad','PROJECT',true,true),
('60610000-0000-4000-8000-000000000007','m2.evaluations.delete','Eliminar análisis e incidencias conservando auditoría','PROJECT',true,false);
INSERT INTO autorizacion.rol_permiso(role_id,permission_id)
SELECT r.id,p.id FROM autorizacion.rol r CROSS JOIN autorizacion.permiso p
WHERE (r.code='ANALISTA_CALIDAD' AND p.code LIKE 'm2.%')
   OR (r.code IN ('GESTOR_CATALOGO','RESPONSABLE_GOBIERNO','ANALISTA_NEGOCIO') AND p.code='m2.results.read');
