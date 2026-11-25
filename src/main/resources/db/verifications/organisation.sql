-- Audit de l'organisation : chaque ligne est une incohérence (aucune ligne = tout est cohérent).
-- Direction > service > division ; les agents sont dans les divisions ; chaque
-- structure désigne le poste de son responsable.
SELECT 'chef de division hors de sa division' AS anomalie, dv.code AS structure, p.intitule AS detail
FROM division dv JOIN poste p ON p.id = dv.responsable_poste_id
WHERE p.division_id IS DISTINCT FROM dv.id
UNION ALL SELECT 'chef de service hors de son service ou dans une division', s.code, p.intitule
FROM service s JOIN poste p ON p.id = s.responsable_poste_id
WHERE p.service_id <> s.id OR p.division_id IS NOT NULL
UNION ALL SELECT 'directeur hors de sa direction ou dans une division', d.nom, p.intitule
FROM direction d JOIN poste p ON p.id = d.responsable_poste_id JOIN service s ON s.id = p.service_id
WHERE s.direction_id IS DISTINCT FROM d.id OR p.division_id IS NOT NULL
UNION ALL SELECT 'poste qui dirige deux niveaux', p.intitule, p.id::text
FROM poste p
WHERE (EXISTS (SELECT 1 FROM direction d WHERE d.responsable_poste_id = p.id)::int
     + EXISTS (SELECT 1 FROM service s WHERE s.responsable_poste_id = p.id)::int
     + EXISTS (SELECT 1 FROM division dv WHERE dv.responsable_poste_id = p.id)::int) > 1
UNION ALL SELECT 'poste d''agent hors division', s.code, p.intitule
FROM poste p JOIN service s ON s.id = p.service_id
WHERE p.division_id IS NULL
  AND NOT EXISTS (SELECT 1 FROM service s2 WHERE s2.responsable_poste_id = p.id)
  AND NOT EXISTS (SELECT 1 FROM direction d WHERE d.responsable_poste_id = p.id)
UNION ALL SELECT 'affectation dans un autre service que celui du poste', e.matricule, p.intitule
FROM affectation a JOIN poste p ON p.id = a.poste_id JOIN employe e ON e.id = a.employe_id
WHERE a.date_fin IS NULL AND a.service_id <> p.service_id
UNION ALL SELECT 'service sans division', s.code, s.nom
FROM service s WHERE NOT EXISTS (SELECT 1 FROM division dv WHERE dv.service_id = s.id)
ORDER BY 1, 2;
