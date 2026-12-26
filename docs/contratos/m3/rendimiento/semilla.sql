-- Datos sintéticos de carga para medir M3. Solo para una base de pruebas dedicada, nunca para desarrollo
-- compartido ni producción. Identificadores deterministas (md5) para repetir la medición.
-- Uso: psql -v proyecto=<uuid> -v otro=<uuid> -v actor=<uuid> -f semilla.sql
\set ON_ERROR_STOP on
BEGIN;

CREATE TEMP TABLE parametros AS SELECT :'proyecto'::uuid AS p, :'otro'::uuid AS o, :'actor'::uuid AS a,
  timestamptz '2026-12-01T00:00:00Z' AS t0;

-- 5 000 políticas por proyecto con 2 reglas cada una.
INSERT INTO versionado.version_recurso(id, project_id, resource_type, resource_id, number, previous_version_id, created_at,
  actor_type, actor_id, reason, representation_version, state_payload, content_hash)
SELECT md5('m3|ver|pol|' || pr.k || '|' || i)::uuid, pr.id, 'gobierno.politica', md5('m3|pol|' || pr.k || '|' || i)::uuid, 1, NULL,
  t0, 'USER', a, 'Semilla de rendimiento', 1, jsonb_build_object('name', 'Política ' || i), md5('m3|pol|' || i) || md5('x' || i)
FROM parametros, LATERAL (VALUES ('p', p), ('o', o)) AS pr(k, id), generate_series(1, 5000) AS i;

INSERT INTO gobierno.politica(id, project_id, name, description, category, owner_id, status, revision, current_version_id,
  created_at, created_by, updated_at)
SELECT md5('m3|pol|' || pr.k || '|' || i)::uuid, pr.id, 'Política de carga ' || lpad(i::text, 5, '0'), 'Generada para medir',
  (ARRAY['CLASIFICACION','PRIVACIDAD','RETENCION','CALIDAD','ACCESO','OTRA'])[1 + i % 6], a,
  (ARRAY['DRAFT','ACTIVE','INACTIVE','RETIRED'])[1 + i % 4], 0, md5('m3|ver|pol|' || pr.k || '|' || i)::uuid,
  t0 + i * interval '1 minute', a, t0 + i * interval '1 minute'
FROM parametros, LATERAL (VALUES ('p', p), ('o', o)) AS pr(k, id), generate_series(1, 5000) AS i;

INSERT INTO gobierno.regla_politica(id, policy_id, project_id, rule_type, parameter, created_at, created_by)
SELECT md5('m3|regla|' || pr.k || '|' || i || '|' || r)::uuid, md5('m3|pol|' || pr.k || '|' || i)::uuid, pr.id,
  (ARRAY['REQUIERE_RESPONSABLE','REQUIERE_CLASIFICACION'])[r], NULL, t0, a
FROM parametros, LATERAL (VALUES ('p', p), ('o', o)) AS pr(k, id), generate_series(1, 5000) AS i, generate_series(1, 2) AS r;

-- La primera política del proyecto llega a 300 versiones encadenadas (la 1 ya existe).
INSERT INTO versionado.version_recurso(id, project_id, resource_type, resource_id, number, previous_version_id, created_at,
  actor_type, actor_id, reason, representation_version, state_payload, content_hash)
SELECT md5('m3|ver|larga|' || n)::uuid, p, 'gobierno.politica', md5('m3|pol|p|1')::uuid, n,
  CASE WHEN n = 2 THEN md5('m3|ver|pol|p|1')::uuid ELSE md5('m3|ver|larga|' || (n - 1))::uuid END, t0 + n * interval '1 hour',
  'USER', a, 'Cambio ' || n, 1, jsonb_build_object('name', 'Política de carga 00001', 'description', 'Revisión ' || n,
  'status', (ARRAY['DRAFT','ACTIVE','INACTIVE'])[1 + n % 3]), md5('larga' || n) || md5('y' || n)
FROM parametros, generate_series(2, 300) AS n
ORDER BY n;

-- 200 000 eventos de auditoría por proyecto en 90 días.
INSERT INTO auditoria.evento(id, actor_type, actor_id, project_id, resource_type, resource_id, action, occurred_at, outcome,
  request_id, safe_details, organization_id)
SELECT md5('m3|evento|' || pr.k || '|' || i)::uuid, 'USER', a, pr.id,
  (ARRAY['gobierno.politica','gobierno.ficha_activo','gobierno.relacion_linaje','catalogo.activo'])[1 + i % 4],
  md5('m3|recurso|' || i % 1000)::uuid,
  (ARRAY['m3.policies.create','m3.policies.update','m3.policies.lifecycle','m3.asset_profiles.update','m3.lineage.create',
         'm3.compliance.evaluate','m1.assets.register','tc.project_membership.assign'])[1 + i % 8],
  t0 - (i % 129600) * interval '1 minute', (ARRAY['SUCCESS','SUCCESS','SUCCESS','FAILURE','DENIED'])[1 + i % 5],
  md5('m3|req|' || i)::uuid, '{}'::jsonb, (SELECT organization_id FROM contexto.proyecto WHERE id = pr.id)
FROM parametros, LATERAL (VALUES ('p', p), ('o', o)) AS pr(k, id), generate_series(1, 200000) AS i;

-- Linaje: árbol de 6 niveles con 3 ramas por nodo hacia orígenes y destinos (2 184 relaciones),
-- más una cadena de 2 000 activos para el peor caso de la comprobación de ciclos.
CREATE TEMP TABLE arbol AS
SELECT lado, nivel, idx,
  CASE WHEN nivel = 0 THEN md5('m3|activo|raiz')::uuid ELSE md5('m3|activo|' || lado || '|' || nivel || '|' || idx)::uuid END AS nodo,
  CASE WHEN nivel <= 1 THEN md5('m3|activo|raiz')::uuid ELSE md5('m3|activo|' || lado || '|' || (nivel - 1) || '|' || (idx / 3))::uuid END AS padre
FROM (VALUES (-1), (1)) AS l(lado), generate_series(1, 6) AS nivel, LATERAL generate_series(0, (3 ^ nivel)::int - 1) AS idx;

CREATE TEMP TABLE aristas AS
SELECT md5('m3|rel|' || nodo)::uuid AS id, CASE WHEN lado < 0 THEN nodo ELSE padre END AS origen,
  CASE WHEN lado < 0 THEN padre ELSE nodo END AS destino FROM arbol
UNION ALL
SELECT md5('m3|rel|cadena|' || n)::uuid, md5('m3|cadena|' || n)::uuid, md5('m3|cadena|' || (n + 1))::uuid
FROM generate_series(1, 2000) AS n;

INSERT INTO versionado.version_recurso(id, project_id, resource_type, resource_id, number, previous_version_id, created_at,
  actor_type, actor_id, reason, representation_version, state_payload, content_hash)
SELECT md5('m3|ver|' || x.id)::uuid, p, 'gobierno.relacion_linaje', x.id, 1, NULL, t0, 'USER', a, 'Semilla de rendimiento', 1,
  jsonb_build_object('status', 'ACTIVE'), md5('rel' || x.id) || md5('z' || x.id)
FROM parametros, aristas AS x;

INSERT INTO gobierno.relacion_linaje(id, project_id, origin_asset_id, target_asset_id, relation_type, description, status,
  current_version_id, created_at, created_by)
SELECT x.id, p, x.origen, x.destino, 'ALIMENTA', '', 'ACTIVE', md5('m3|ver|' || x.id)::uuid, t0, a
FROM parametros, aristas AS x;

COMMIT;
ANALYZE versionado.version_recurso, gobierno.politica, gobierno.regla_politica, gobierno.relacion_linaje, auditoria.evento;
