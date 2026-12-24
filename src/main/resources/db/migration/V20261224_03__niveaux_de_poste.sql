-- Les niveaux de poste, lus dans l'organigramme : 0 agent, 1 chef de division,
-- 2 chef de service, 3 directeur, 4 Directeur Général. Une seule règle pour
-- toute l'application : un agent monte d'un niveau au plus.
CREATE OR REPLACE FUNCTION niveau_poste(p_poste_id INTEGER) RETURNS INTEGER
LANGUAGE sql STABLE AS $$
    SELECT COALESCE(4 - MIN(r.rang), 0) FROM responsabilite r WHERE r.poste_id = p_poste_id;
$$;

-- Un avertissement pour le chef du Service du Personnel (par exemple un agent qui descend de niveau).
ALTER TABLE notification DROP CONSTRAINT notification_type_check;
ALTER TABLE notification ADD CONSTRAINT notification_type_check CHECK (type IN (
    'NOUVEL_AGENT', 'ANCIENNETE_UN_MOIS', 'ANCIENNETE_ATTEINTE', 'RETRAITE_PROCHE',
    'DOCUMENT_ACCEPTE', 'DOCUMENT_REFUSE', 'DOCUMENT_APPLIQUE', 'DOCUMENT_APPLICABLE',
    'DECISION_PROCHE', 'DECISION_APPLIQUEE', 'DECISION_ECHEC', 'AVERTISSEMENT'
));
