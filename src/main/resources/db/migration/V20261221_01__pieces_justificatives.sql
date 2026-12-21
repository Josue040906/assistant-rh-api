-- Pièces justificatives des opérations de carrière.
--
-- piece_requise : la liste des pièces de chaque opération, réglable dans le
-- Paramétrage par le Service du Personnel. Une pièce retirée de la liste est
-- seulement désactivée : les dossiers qui l'ont reçue la gardent.
--
-- operation_rh : une opération d'un agent, désignée par ce qui la rend unique
-- partout dans SYGPERS (l'agent, la nature de l'opération, sa date d'effet),
-- que l'opération passe par une demande, une décision programmée ou une
-- décision enregistrée tout de suite. La demande ou la décision d'origine est
-- notée quand on la connaît.
--
-- operation_piece : une pièce reçue pour une opération, soit un fichier (pièce
-- scannée), soit « au dossier papier », avec qui l'a indiquée et quand.
-- Aucune donnée existante n'est modifiée.

CREATE TABLE piece_requise (
    id SERIAL PRIMARY KEY,
    operation_code VARCHAR(20) NOT NULL CHECK (operation_code IN (
        'AVANCEMENT', 'RECLASSEMENT', 'TITULARISATION', 'MUTATION', 'RETRAITE', 'CONGE', 'DEPART'
    )),
    libelle VARCHAR(150) NOT NULL,
    obligatoire BOOLEAN NOT NULL DEFAULT FALSE,
    ordre SMALLINT NOT NULL DEFAULT 0,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    UNIQUE (operation_code, libelle)
);
CREATE INDEX ix_piece_requise_operation ON piece_requise (operation_code, active, ordre);

CREATE TABLE operation_rh (
    id SERIAL PRIMARY KEY,
    employe_id INTEGER NOT NULL REFERENCES employe(id) ON DELETE CASCADE,
    operation_code VARCHAR(20) NOT NULL CHECK (operation_code IN (
        'AVANCEMENT', 'RECLASSEMENT', 'TITULARISATION', 'MUTATION', 'RETRAITE', 'CONGE', 'DEPART'
    )),
    date_effet DATE NOT NULL,
    document_id INTEGER REFERENCES document(id) ON DELETE SET NULL,
    decision_id BIGINT REFERENCES decision_programmee(id) ON DELETE SET NULL,
    cree_par INTEGER REFERENCES utilisateur(id),
    cree_le TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (employe_id, operation_code, date_effet)
);

CREATE TABLE operation_piece (
    id SERIAL PRIMARY KEY,
    operation_id INTEGER NOT NULL REFERENCES operation_rh(id) ON DELETE CASCADE,
    piece_requise_id INTEGER NOT NULL REFERENCES piece_requise(id),
    piece_scannee_id INTEGER REFERENCES piece_scannee(id) ON DELETE SET NULL,
    papier BOOLEAN NOT NULL DEFAULT FALSE,
    indique_par INTEGER REFERENCES utilisateur(id),
    indique_le TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (operation_id, piece_requise_id),
    CHECK (piece_scannee_id IS NOT NULL OR papier)
);

-- Le fichier d'une pièce justificative est une pièce scannée attachée à l'opération.
ALTER TABLE piece_scannee DROP CONSTRAINT IF EXISTS piece_scannee_cible_type_check;
ALTER TABLE piece_scannee ADD CONSTRAINT piece_scannee_cible_type_check
    CHECK (cible_type IN ('DOCUMENT', 'DIPLOME', 'AGENT', 'OPERATION'));

-- Liste de départ, proposée le 2026-12-21 en attendant celle du Service du
-- Personnel : trois pièces au plus par opération, à modifier dans le Paramétrage.
INSERT INTO piece_requise (operation_code, libelle, obligatoire, ordre) VALUES
    ('AVANCEMENT', 'Décision d''avancement signée', TRUE, 1),
    ('AVANCEMENT', 'Fiche de notation de l''année', FALSE, 2),
    ('RECLASSEMENT', 'Décision de reclassement signée', TRUE, 1),
    ('RECLASSEMENT', 'Copie certifiée du diplôme', TRUE, 2),
    ('RECLASSEMENT', 'Attestation d''équivalence du diplôme', FALSE, 3),
    ('TITULARISATION', 'Décision de titularisation signée', TRUE, 1),
    ('TITULARISATION', 'Rapport de fin de stage', TRUE, 2),
    ('TITULARISATION', 'Fiche de notation', FALSE, 3),
    ('MUTATION', 'Décision de mutation signée', TRUE, 1),
    ('MUTATION', 'Lettre de demande de l''agent', FALSE, 2),
    ('MUTATION', 'Avis du chef de service', FALSE, 3),
    ('RETRAITE', 'Décision d''admission à la retraite signée', TRUE, 1),
    ('RETRAITE', 'Copie d''acte de naissance', TRUE, 2),
    ('RETRAITE', 'État des services', FALSE, 3),
    ('CONGE', 'Décision de congé signée', TRUE, 1),
    ('CONGE', 'Justificatif (certificat médical, etc.)', FALSE, 2),
    ('DEPART', 'Acte justifiant le départ (lettre de démission, acte de décès…)', TRUE, 1),
    ('DEPART', 'Décision de radiation des cadres signée', FALSE, 2);
