-- M3 / auditoría y versiones unificadas con el tronco común.
-- Desde aquí M3 escribe y lee auditoria.evento y versionado.version_recurso (V1), el mismo registro
-- que identidad, contexto, cuentas, secretos y catálogo. Las tablas gobierno.evento_auditoria y
-- gobierno.version_recurso (V30) se conservan como histórico de solo lectura: no se borran.

-- 1. Contexto de empresa en el evento común. Opcional: los eventos anteriores y los escritores que
--    no lo informan siguen siendo válidos. No se rellena en eventos existentes porque el historial
--    es inmutable; con proyecto, la empresa se obtiene de contexto.proyecto.
ALTER TABLE auditoria.evento
    ADD COLUMN organization_id uuid REFERENCES contexto.organizacion(id) ON DELETE RESTRICT;

-- 2. Índices para las consultas de M3 (supervisión, historial de un recurso y de un activo).
CREATE INDEX evento_project_time_id_idx ON auditoria.evento(project_id, occurred_at DESC, id DESC);
CREATE INDEX evento_organization_time_idx ON auditoria.evento(organization_id, occurred_at DESC, id DESC);
CREATE INDEX evento_resource_idx ON auditoria.evento(resource_type, resource_id);
CREATE INDEX evento_actor_idx ON auditoria.evento(actor_id);

-- 3. Traslado del histórico de M3. Se copian con sus mismos identificadores los eventos cuyo
--    proyecto y empresa existen en el tronco (las claves foráneas del tronco lo exigen). Lo que no
--    cumpla queda solo en las tablas antiguas, que siguen consultables por SQL.
INSERT INTO auditoria.evento(id, actor_type, actor_id, organization_id, project_id, resource_type, resource_id,
        action, occurred_at, outcome, request_id, safe_details)
SELECT e.id, e.actor_type, e.actor_id, e.organization_id, e.project_id, e.resource_type, e.resource_id,
        e.action, e.occurred_at, e.outcome, e.request_id, e.safe_details
FROM gobierno.evento_auditoria e
WHERE (e.project_id IS NULL OR EXISTS (SELECT 1 FROM contexto.proyecto p WHERE p.id = e.project_id))
  AND (e.organization_id IS NULL OR EXISTS (SELECT 1 FROM contexto.organizacion o WHERE o.id = e.organization_id))
ON CONFLICT (id) DO NOTHING;

-- Versiones de recursos cuyo proyecto existe. La cadena previous_version_id se copia completa en
-- una sola sentencia; si su evento no se pudo trasladar, la versión conserva el dato sin evento.
INSERT INTO versionado.version_recurso(id, project_id, resource_type, resource_id, number, previous_version_id,
        created_at, actor_type, actor_id, reason, representation_version, state_payload, content_hash, audit_event_id)
SELECT v.id, v.project_id, v.resource_type, v.resource_id, v.number, v.previous_version_id,
        v.created_at, v.actor_type, v.actor_id, v.reason, v.representation_version, v.state_payload, v.content_hash,
        CASE WHEN EXISTS (SELECT 1 FROM auditoria.evento e WHERE e.id = v.audit_event_id) THEN v.audit_event_id END
FROM gobierno.version_recurso v
WHERE EXISTS (SELECT 1 FROM contexto.proyecto p WHERE p.id = v.project_id)
ON CONFLICT (id) DO NOTHING;

-- 4. Las tablas de M3 apuntan ahora al registro común. Las claves se crean NOT VALID y se validan
--    después: en una base limpia quedan validadas; si existieran filas antiguas sin trasladar, la
--    clave sigue protegiendo toda fila nueva y se informa con un aviso en lugar de abortar.
ALTER TABLE gobierno.politica DROP CONSTRAINT politica_current_version_id_fkey;
ALTER TABLE gobierno.politica ADD CONSTRAINT politica_current_version_id_fkey
    FOREIGN KEY (current_version_id) REFERENCES versionado.version_recurso(id) ON DELETE RESTRICT NOT VALID;

ALTER TABLE gobierno.ficha_activo DROP CONSTRAINT ficha_activo_current_version_id_fkey;
ALTER TABLE gobierno.ficha_activo ADD CONSTRAINT ficha_activo_current_version_id_fkey
    FOREIGN KEY (current_version_id) REFERENCES versionado.version_recurso(id) ON DELETE RESTRICT NOT VALID;

ALTER TABLE gobierno.evaluacion_cumplimiento DROP CONSTRAINT evaluacion_cumplimiento_profile_version_id_fkey;
ALTER TABLE gobierno.evaluacion_cumplimiento ADD CONSTRAINT evaluacion_cumplimiento_profile_version_id_fkey
    FOREIGN KEY (profile_version_id) REFERENCES versionado.version_recurso(id) ON DELETE RESTRICT NOT VALID;

ALTER TABLE gobierno.evaluacion_cumplimiento DROP CONSTRAINT evaluacion_cumplimiento_audit_event_id_fkey;
ALTER TABLE gobierno.evaluacion_cumplimiento ADD CONSTRAINT evaluacion_cumplimiento_audit_event_id_fkey
    FOREIGN KEY (audit_event_id) REFERENCES auditoria.evento(id) ON DELETE RESTRICT NOT VALID;

ALTER TABLE gobierno.relacion_linaje DROP CONSTRAINT relacion_linaje_current_version_id_fkey;
ALTER TABLE gobierno.relacion_linaje ADD CONSTRAINT relacion_linaje_current_version_id_fkey
    FOREIGN KEY (current_version_id) REFERENCES versionado.version_recurso(id) ON DELETE RESTRICT NOT VALID;

DO $$
DECLARE
    clave record;
BEGIN
    FOR clave IN SELECT * FROM (VALUES
            ('gobierno.politica', 'politica_current_version_id_fkey'),
            ('gobierno.ficha_activo', 'ficha_activo_current_version_id_fkey'),
            ('gobierno.evaluacion_cumplimiento', 'evaluacion_cumplimiento_profile_version_id_fkey'),
            ('gobierno.evaluacion_cumplimiento', 'evaluacion_cumplimiento_audit_event_id_fkey'),
            ('gobierno.relacion_linaje', 'relacion_linaje_current_version_id_fkey')) AS c(tabla, nombre)
    LOOP
        BEGIN
            EXECUTE format('ALTER TABLE %s VALIDATE CONSTRAINT %I', clave.tabla, clave.nombre);
        EXCEPTION WHEN foreign_key_violation THEN
            RAISE NOTICE 'M3: % queda NOT VALID por filas anteriores sin trasladar', clave.nombre;
        END;
    END LOOP;
END;
$$;

-- 5. Las tablas antiguas quedan cerradas: cualquier escritura nueva es un error de código.
CREATE FUNCTION gobierno.rechazar_tabla_retirada() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Tabla retirada en V35: usar auditoria.evento y versionado.version_recurso' USING ERRCODE = '23000';
END;
$$;
CREATE TRIGGER evento_auditoria_retirada BEFORE INSERT ON gobierno.evento_auditoria
    FOR EACH ROW EXECUTE FUNCTION gobierno.rechazar_tabla_retirada();
CREATE TRIGGER version_recurso_retirada BEFORE INSERT ON gobierno.version_recurso
    FOR EACH ROW EXECUTE FUNCTION gobierno.rechazar_tabla_retirada();

COMMENT ON TABLE gobierno.evento_auditoria IS 'Retirada en V35: histórico de M3 previo a la unificación; usar auditoria.evento.';
COMMENT ON TABLE gobierno.version_recurso IS 'Retirada en V35: histórico de M3 previo a la unificación; usar versionado.version_recurso.';
