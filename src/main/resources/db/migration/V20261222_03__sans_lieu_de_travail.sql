-- Le lieu de travail est retiré : tous les agents travaillent au même endroit.
-- Une mutation change le poste (et donc le service), jamais un lieu.
ALTER TABLE employe DROP COLUMN IF EXISTS lieu_travail;

-- Un reclassement garde lui-même le grade d'avant et d'après : la période de
-- carrière peut être modifiée sur place (même date d'effet qu'un avancement)
-- et ne permettrait plus de les retrouver.
ALTER TABLE reclassement
    ADD COLUMN IF NOT EXISTS echelon_avant_id INTEGER REFERENCES echelon(id),
    ADD COLUMN IF NOT EXISTS echelon_apres_id INTEGER REFERENCES echelon(id);

-- Reprise : le grade écrit dans l'ancien texte du journal (« Grade : 1C1E (indice 620)
-- vers 2C2E »), sinon celui des périodes de carrière.
UPDATE reclassement r
SET echelon_avant_id = COALESCE(
        (SELECT ec.id FROM echelon ec
         WHERE ec.code = substring(a.description FROM 'Grade : ([A-Z0-9]+) \(') ORDER BY ec.id LIMIT 1),
        (SELECT h.echelon_id FROM historique_carriere h WHERE h.id = r.historique_avant_id)),
    echelon_apres_id = COALESCE(
        (SELECT ec.id FROM echelon ec
         WHERE ec.code = substring(a.description FROM 'Grade : [A-Z0-9]+ \(indice [0-9]+\) vers ([A-Z0-9]+)')
         ORDER BY ec.id LIMIT 1),
        (SELECT h.echelon_id FROM historique_carriere h WHERE h.id = r.historique_apres_id))
FROM activite a
WHERE a.id = r.id_activite
  AND r.echelon_avant_id IS NULL;

-- Le journal des reclassements : un texte court, comme celui que l'API écrit
-- désormais (le détail reste dans la table reclassement).
UPDATE activite a
SET description = 'Reclassement de l''agent ' || e.matricule
        || ' selon le diplôme ' || nd.libelle
        || ' : catégorie ' || ca.code || ' vers ' || cp.code
        || COALESCE(', grade ' || eav.code || ' vers ' || eap.code, '')
        || ', à compter du ' || to_char(r.date_effet, 'DD/MM/YYYY') || '.'
        || COALESCE(' ' || substring(a.description FROM 'Décision signée par .*$'), '')
FROM reclassement r
JOIN employe e ON e.id = r.employe_id
JOIN employe_diplome ed ON ed.id = r.employe_diplome_id
JOIN niveau_diplome nd ON nd.id = ed.niveau_id
JOIN categorie ca ON ca.id = r.categorie_avant_id
JOIN categorie cp ON cp.id = r.categorie_apres_id
LEFT JOIN echelon eav ON eav.id = r.echelon_avant_id
LEFT JOIN echelon eap ON eap.id = r.echelon_apres_id
WHERE a.id = r.id_activite
  AND a.description LIKE '%Résultat RECLASSIFIED%';
