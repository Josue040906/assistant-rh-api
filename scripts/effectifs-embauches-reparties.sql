-- Correction des agents fictifs MEF-AG-* créés par une première version de
-- scripts/organisation-effectifs.sql : leur embauche tombait seulement en 2004,
-- 2011 ou 2018. Elle est répartie de 2004 à 2024 (les stagiaires gardent 2025) ;
-- naissance, diplôme, affectation et carrière suivent. À passer une fois, puis
-- scripts/carrieres-manquantes.sql reconstruit leurs carrières.
BEGIN;
CREATE TEMP TABLE reparties ON COMMIT DROP AS
SELECT e.id, substr(e.matricule, 8)::int AS n,
       make_date(2004 + (substr(e.matricule, 8)::int * 5) % 21, 1 + (substr(e.matricule, 8)::int * 7) % 12,
                 1 + (substr(e.matricule, 8)::int * 3) % 27) AS embauche
FROM employe e JOIN type_emploi te ON te.id = e.type_emploi_id
WHERE e.matricule LIKE 'MEF-AG-%' AND te.nom <> 'Stagiaire'
  AND NOT EXISTS (SELECT 1 FROM affectation a WHERE a.employe_id = e.id AND a.date_fin IS NOT NULL);

UPDATE employe e SET date_embauche = r.embauche,
    date_naissance = (r.embauche - make_interval(years => 22 + r.n % 9, days => r.n % 200))::date
FROM reparties r WHERE e.id = r.id;
UPDATE employe_diplome d SET date_obtention = (r.embauche - INTERVAL '10 months')::date
FROM reparties r WHERE d.employe_id = r.id AND d.principal;
UPDATE affectation a SET date_debut = r.embauche
FROM reparties r WHERE a.employe_id = r.id AND a.date_fin IS NULL;
DELETE FROM historique_carriere h USING reparties r WHERE h.employe_id = r.id;
COMMIT;
