-- Los CSV anteriores conservan su declaración original; se permite resolver su perfil para reglas.
ALTER TABLE m2.csv_inputs ADD COLUMN types_confirmed boolean NOT NULL DEFAULT false;
-- Cada ejecución congela los perfiles locales y de referencia. Las anteriores usan sus tipos originales.
ALTER TABLE m2.evaluations ADD COLUMN input_profiles jsonb NOT NULL DEFAULT '{}'::jsonb;
