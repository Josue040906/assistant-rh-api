-- Cohérence de la carrière, garantie par la base elle-même.
--
-- 1. Deux périodes d'un même agent ne se chevauchent jamais : ni deux situations
--    de carrière (grade), ni deux affectations. Les bornes sont incluses : une
--    période close le veille du début de la suivante, comme le fait le code.
--    Un index unique garantissait déjà une seule période ouverte par agent.
-- 2. La catégorie de la fiche agent (employe.categorie_id) suit toujours celle
--    de sa situation de carrière en cours : un script ou une saisie qui change
--    l'historique ne peut plus les désaccorder. Sans situation en cours (agent
--    parti), la fiche garde sa dernière catégorie.

CREATE EXTENSION IF NOT EXISTS btree_gist;

ALTER TABLE historique_carriere
    ADD CONSTRAINT ex_historique_carriere_sans_chevauchement
    EXCLUDE USING gist (employe_id WITH =, daterange(date_debut, date_fin, '[]') WITH &&);

ALTER TABLE affectation
    ADD CONSTRAINT ex_affectation_sans_chevauchement
    EXCLUDE USING gist (employe_id WITH =, daterange(date_debut, date_fin, '[]') WITH &&);

CREATE OR REPLACE FUNCTION synchroniser_categorie_employe() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    agent INTEGER := CASE WHEN TG_OP = 'DELETE' THEN OLD.employe_id ELSE NEW.employe_id END;
BEGIN
    UPDATE employe e
    SET categorie_id = h.categorie_id
    FROM historique_carriere h
    WHERE e.id = agent
      AND h.employe_id = agent
      AND h.date_fin IS NULL
      AND h.categorie_id IS NOT NULL
      AND e.categorie_id IS DISTINCT FROM h.categorie_id;
    RETURN NULL;
END;
$$;

CREATE TRIGGER tr_historique_carriere_categorie
    AFTER INSERT OR DELETE OR UPDATE OF categorie_id, date_fin ON historique_carriere
    FOR EACH ROW EXECUTE FUNCTION synchroniser_categorie_employe();

-- Contrôle : la fiche et la situation en cours concordent pour tous les agents.
DO $$
DECLARE
    ecarts INTEGER;
BEGIN
    SELECT count(*) INTO ecarts
    FROM employe e
    JOIN historique_carriere h ON h.employe_id = e.id AND h.date_fin IS NULL
    WHERE h.categorie_id IS NOT NULL AND h.categorie_id IS DISTINCT FROM e.categorie_id;
    IF ecarts > 0 THEN
        RAISE EXCEPTION '% agent(s) ont une catégorie différente de leur situation en cours : à corriger avant cette migration.', ecarts;
    END IF;
END;
$$;
