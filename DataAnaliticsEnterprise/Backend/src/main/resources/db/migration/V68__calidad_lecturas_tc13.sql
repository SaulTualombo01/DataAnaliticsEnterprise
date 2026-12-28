-- M2: dos orígenes de evaluación, sin copiar contenido live ni alterar TC13/M1.
ALTER TABLE m2.evaluations ADD COLUMN origin jsonb;
ALTER TABLE m2.evaluations ADD COLUMN read_id uuid REFERENCES lectura.recibo(id) ON DELETE RESTRICT;
ALTER TABLE m2.evaluations DROP CONSTRAINT evaluations_asset_id_project_id_fkey;
ALTER TABLE m2.evaluations ADD COLUMN csv_asset_id uuid
    GENERATED ALWAYS AS (CASE WHEN origin IS NULL THEN asset_id END) STORED;
ALTER TABLE m2.evaluations ADD CONSTRAINT evaluations_csv_input_fk
    FOREIGN KEY(csv_asset_id,project_id) REFERENCES m2.csv_inputs(id,project_id);
ALTER TABLE m2.evaluations ADD CONSTRAINT evaluations_origin_check CHECK (
    (origin IS NULL AND read_id IS NULL) OR
    (origin IS NOT NULL AND COALESCE(origin->>'input_kind' = 'TC13_LIVE',false)
     AND (state <> 'COMPLETED' OR read_id IS NOT NULL)));
ALTER TABLE m2.evaluations ADD CONSTRAINT evaluations_asset_project_unique UNIQUE(id,project_id,asset_id);
CREATE INDEX evaluations_read_idx ON m2.evaluations(project_id,read_id) WHERE read_id IS NOT NULL;

-- La incidencia hereda su activo/proyecto de la evaluación, también para entradas TC13.
ALTER TABLE m2.incidents DROP CONSTRAINT incidents_asset_id_project_id_fkey;
ALTER TABLE m2.incidents DROP CONSTRAINT incidents_evaluation_id_project_id_fkey;
ALTER TABLE m2.incidents ADD CONSTRAINT incidents_evaluation_asset_fk
    FOREIGN KEY(evaluation_id,project_id,asset_id) REFERENCES m2.evaluations(id,project_id,asset_id) ON DELETE CASCADE;
