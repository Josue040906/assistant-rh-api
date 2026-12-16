-- Décisions programmées : une décision signée dont la date d'effet est à venir
-- (avancement, titularisation, reclassement, mutation, retraite, départ décidé).
-- Elle est appliquée automatiquement le jour de son effet ; le Service du
-- Personnel est prévenu un mois puis une semaine avant, et à l'application.
CREATE TABLE IF NOT EXISTS decision_programmee (
    id BIGSERIAL PRIMARY KEY,
    type_code VARCHAR(20) NOT NULL CHECK (type_code IN (
        'AVANCEMENT', 'TITULARISATION', 'RECLASSEMENT', 'MUTATION', 'RETRAITE', 'DEPART'
    )),
    employe_id INTEGER NOT NULL REFERENCES employe(id),
    date_effet DATE NOT NULL,
    reference_acte VARCHAR(300) NOT NULL,
    donnees JSONB NOT NULL DEFAULT '{}'::jsonb,
    statut VARCHAR(12) NOT NULL DEFAULT 'PROGRAMMEE' CHECK (statut IN (
        'PROGRAMMEE', 'APPLIQUEE', 'ANNULEE', 'ECHEC'
    )),
    motif TEXT,
    cree_par INTEGER NOT NULL REFERENCES utilisateur(id),
    cree_le TIMESTAMPTZ NOT NULL DEFAULT now(),
    traitee_par INTEGER REFERENCES utilisateur(id),
    traitee_le TIMESTAMPTZ
);

-- Une seule décision programmée par opération et par agent ; un seul départ
-- (retraite ou autre motif) programmé par agent.
CREATE UNIQUE INDEX IF NOT EXISTS decision_programmee_une_par_operation
    ON decision_programmee (employe_id, type_code) WHERE statut = 'PROGRAMMEE';
CREATE UNIQUE INDEX IF NOT EXISTS decision_programmee_un_depart
    ON decision_programmee (employe_id)
    WHERE statut = 'PROGRAMMEE' AND type_code IN ('RETRAITE', 'DEPART');
CREATE INDEX IF NOT EXISTS decision_programmee_echeance
    ON decision_programmee (date_effet) WHERE statut = 'PROGRAMMEE';

ALTER TABLE notification DROP CONSTRAINT notification_type_check;
ALTER TABLE notification ADD CONSTRAINT notification_type_check CHECK (type IN (
    'NOUVEL_AGENT', 'ANCIENNETE_UN_MOIS', 'ANCIENNETE_ATTEINTE', 'RETRAITE_PROCHE',
    'DOCUMENT_ACCEPTE', 'DOCUMENT_REFUSE', 'DOCUMENT_APPLIQUE', 'DOCUMENT_APPLICABLE',
    'DECISION_PROCHE', 'DECISION_APPLIQUEE', 'DECISION_ECHEC'
));
