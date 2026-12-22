-- Les adresses des agents se limitent à Antananarivo et à ses environs : les
-- six arrondissements de la commune urbaine et les trois districts voisins
-- (Antananarivo Atsimondrano, Antananarivo Avaradrano, Ambohidratrimo).
-- Le référentiel ne garde que ces localités : le choix d'une adresse ne
-- propose plus que la région Analamanga et ces neuf districts.
-- Le lieu de naissance (table ville) ne change pas.
CREATE TEMP TABLE localite_gardee AS
WITH RECURSIVE zone AS (
    SELECT d.id
    FROM localite d
    JOIN localite r ON r.id = d.parent_id AND r.niveau = 'REGION' AND r.nom = 'Analamanga'
    WHERE d.niveau = 'DISTRICT'
      AND d.nom IN ('1er Arrondissement', '2e Arrondissement', '3e Arrondissement',
                    '4e Arrondissement', '5e Arrondissement', '6e Arrondissement',
                    'Antananarivo Atsimondrano', 'Antananarivo Avaradrano', 'Ambohidratrimo')
    UNION ALL
    SELECT l.id FROM localite l JOIN zone z ON l.parent_id = z.id
)
SELECT id FROM zone
UNION
SELECT id FROM localite WHERE niveau = 'REGION' AND nom = 'Analamanga';

-- Garde-fou : sans la zone, on ne supprime rien.
DO $$
BEGIN
    IF (SELECT count(*) FROM localite_gardee) < 10 THEN
        RAISE EXCEPTION 'Zone d''Antananarivo introuvable dans le référentiel des localités.';
    END IF;
END $$;

-- Une résidence hors de la zone est détachée ; l'adresse écrite reste lisible.
UPDATE employe
SET localite_residence_id = NULL
WHERE localite_residence_id IS NOT NULL
  AND localite_residence_id NOT IN (SELECT id FROM localite_gardee);

-- Du bas vers le haut : un parent n'est supprimé qu'après ses enfants.
DELETE FROM localite WHERE niveau = 'FOKONTANY' AND id NOT IN (SELECT id FROM localite_gardee);
DELETE FROM localite WHERE niveau = 'COMMUNE'   AND id NOT IN (SELECT id FROM localite_gardee);
DELETE FROM localite WHERE niveau = 'DISTRICT'  AND id NOT IN (SELECT id FROM localite_gardee);
DELETE FROM localite WHERE niveau = 'REGION'    AND id NOT IN (SELECT id FROM localite_gardee);
