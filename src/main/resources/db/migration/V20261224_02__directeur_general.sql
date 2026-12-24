-- La DGBF (Direction Générale du Budget et des Finances) : toute l'organisation,
-- au-dessus des directions. Son chef est le Directeur Général : il est le
-- supérieur des directeurs et signe les lettres.

CREATE TABLE organisation (
    id INTEGER PRIMARY KEY CHECK (id = 1),           -- une seule ligne
    sigle VARCHAR(20) NOT NULL,
    nom VARCHAR(200) NOT NULL,
    responsable_poste_id INTEGER UNIQUE REFERENCES poste(id) ON DELETE SET NULL
);

-- Comme pour les directions : seul un agent qui peut diriger occupe ce poste.
CREATE TRIGGER organisation_designation_reservee
    BEFORE INSERT OR UPDATE OF responsable_poste_id ON organisation
    FOR EACH ROW EXECUTE FUNCTION verifier_designation_direction();

-- Le poste du Directeur Général, rattaché au Service de l'Administration
-- Générale, comme le poste d'un directeur est rattaché à un service.
INSERT INTO poste (intitule, description, service_id, nombre_places)
SELECT 'Directeur Général', 'Dirige la DGBF et signe les lettres.', s.id, 1
FROM service s WHERE s.code = 'SAG';

INSERT INTO organisation (id, sigle, nom, responsable_poste_id)
SELECT 1, 'DGBF', 'Direction Générale du Budget et des Finances', p.id
FROM poste p JOIN service s ON s.id = p.service_id
WHERE s.code = 'SAG' AND p.intitule = 'Directeur Général';

-- Les responsables : le Directeur Général s'ajoute au-dessus des directeurs (rang 0).
CREATE OR REPLACE VIEW responsabilite AS
SELECT o.responsable_poste_id AS poste_id,
       'GENERALE'::character varying AS niveau,
       0 AS rang,
       o.id AS structure_id,
       o.nom AS structure,
       NULL::integer AS direction_id,
       NULL::integer AS service_id,
       NULL::integer AS division_id
FROM organisation o
WHERE o.responsable_poste_id IS NOT NULL
UNION ALL
SELECT d.responsable_poste_id, 'DIRECTION'::character varying(10), 1, d.id, d.nom, d.id, NULL::integer, NULL::integer
FROM direction d
WHERE d.responsable_poste_id IS NOT NULL
UNION ALL
SELECT s.responsable_poste_id, 'SERVICE'::character varying(10), 2, s.id, s.nom, s.direction_id, s.id, NULL::integer
FROM service s
WHERE s.responsable_poste_id IS NOT NULL
UNION ALL
SELECT dv.responsable_poste_id, 'DIVISION'::character varying(10), 3, dv.id, dv.nom, s.direction_id, s.id, dv.id
FROM division dv
JOIN service s ON s.id = dv.service_id
WHERE dv.responsable_poste_id IS NOT NULL;
