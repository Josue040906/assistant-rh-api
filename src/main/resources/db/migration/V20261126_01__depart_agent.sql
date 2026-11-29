-- Départs des agents : retraite, démission, fin de contrat, détachement,
-- disponibilité, décès, licenciement. Un agent part au plus une fois ; son
-- départ ferme son affectation et sa période de carrière (comme la retraite).
-- La retraite garde son propre parcours (demande ou bouton Retraite) et
-- s'inscrit aussi ici, motif RETRAITE.

CREATE TABLE depart_agent (
    id INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    employe_id INTEGER NOT NULL UNIQUE REFERENCES employe(id) ON DELETE CASCADE,
    date_depart DATE NOT NULL,
    motif VARCHAR(20) NOT NULL CHECK (motif IN ('RETRAITE', 'DEMISSION', 'FIN_CONTRAT', 'DETACHEMENT',
                                                'DISPONIBILITE', 'DECES', 'LICENCIEMENT')),
    -- « Décision signée par … » : le départ enregistre une décision déjà signée.
    reference_acte TEXT,
    observation TEXT,
    saisi_par INTEGER REFERENCES utilisateur(id) ON DELETE SET NULL,
    saisi_le TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_depart_agent_date ON depart_agent (date_depart);

-- Reprise : les retraites déjà enregistrées.
INSERT INTO depart_agent (employe_id, date_depart, motif, observation)
SELECT id, date_retraite, 'RETRAITE', 'Reprise des départs à la retraite déjà enregistrés'
FROM employe
WHERE date_retraite IS NOT NULL;

-- Un agent est en activité tant qu'aucun départ n'est enregistré : seule
-- définition, utilisée par toutes les requêtes.
CREATE FUNCTION agent_en_activite(p_employe_id INTEGER) RETURNS BOOLEAN
LANGUAGE sql STABLE AS $$
    SELECT NOT EXISTS (SELECT 1 FROM depart_agent d WHERE d.employe_id = p_employe_id)
$$;
