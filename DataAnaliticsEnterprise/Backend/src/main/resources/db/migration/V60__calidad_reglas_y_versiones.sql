CREATE SCHEMA m2;

CREATE TABLE m2.quality_rules (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES contexto.proyecto(id) ON DELETE RESTRICT,
    asset_id uuid NOT NULL,
    name text NOT NULL CHECK (length(btrim(name)) BETWEEN 1 AND 160),
    enabled boolean NOT NULL DEFAULT true,
    revision bigint NOT NULL DEFAULT 0 CHECK (revision >= 0),
    current_version_id uuid NOT NULL,
    created_by uuid NOT NULL REFERENCES identidad.usuario(id) ON DELETE RESTRICT,
    created_at timestamptz NOT NULL,
    UNIQUE (id, project_id)
);
CREATE INDEX quality_rules_project_asset_time_idx
    ON m2.quality_rules(project_id, asset_id, created_at DESC, id);

CREATE TABLE m2.rule_versions (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL,
    rule_id uuid NOT NULL,
    version_number bigint NOT NULL CHECK (version_number > 0),
    definition jsonb NOT NULL CHECK (jsonb_typeof(definition) = 'object'),
    created_by uuid NOT NULL REFERENCES identidad.usuario(id) ON DELETE RESTRICT,
    created_at timestamptz NOT NULL,
    FOREIGN KEY (rule_id, project_id) REFERENCES m2.quality_rules(id, project_id) ON DELETE RESTRICT,
    UNIQUE (rule_id, project_id, version_number),
    UNIQUE (id, rule_id, project_id)
);

-- La creación inserta regla y primera versión dentro de la misma transacción.
ALTER TABLE m2.quality_rules ADD CONSTRAINT quality_rules_current_version_fk
    FOREIGN KEY (current_version_id, id, project_id)
    REFERENCES m2.rule_versions(id, rule_id, project_id)
    DEFERRABLE INITIALLY DEFERRED;

CREATE FUNCTION m2.reject_version_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Las versiones de reglas de calidad son inmutables' USING ERRCODE = '23000';
END;
$$;
CREATE TRIGGER rule_versions_immutable BEFORE UPDATE OR DELETE ON m2.rule_versions
    FOR EACH ROW EXECUTE FUNCTION m2.reject_version_change();

CREATE FUNCTION m2.protect_rule_identity() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (NEW.id, NEW.project_id, NEW.asset_id, NEW.created_by, NEW.created_at)
       IS DISTINCT FROM (OLD.id, OLD.project_id, OLD.asset_id, OLD.created_by, OLD.created_at) THEN
        RAISE EXCEPTION 'La identidad y el origen de la regla son inmutables' USING ERRCODE = '23000';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER quality_rules_identity_immutable BEFORE UPDATE ON m2.quality_rules
    FOR EACH ROW EXECUTE FUNCTION m2.protect_rule_identity();
