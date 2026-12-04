-- Simplification : la table des localités ne garde que ce qui sert.
-- origine, source_name et source_code restent : ils identifient une localité
-- officielle (import idempotent, unicité) et la distinguent d'une saisie manuelle.
-- Les colonnes de suivi de la version importée, jamais lues, sont retirées.
ALTER TABLE localite
    DROP COLUMN source_version,
    DROP COLUMN source_valid_on,
    DROP COLUMN source_valid_to,
    DROP COLUMN source_license,
    DROP COLUMN imported_at;
