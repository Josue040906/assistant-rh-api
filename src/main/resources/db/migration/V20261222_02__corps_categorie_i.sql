-- La catégorie I (CEPE, le niveau le plus bas) était reliée au « Corps des
-- concepteurs », un corps de conception, sans doute parce qu'il était le premier
-- saisi. Elle est reliée à un corps d'exécution, au nom provisoire, à remplacer
-- par le nom officiel quand il sera connu. Le corps des concepteurs est gardé.
-- Le corps d'un agent se déduit de sa catégorie : rien d'autre ne change.
-- L'identifiant du corps est généré par la base (colonne d'identité).
INSERT INTO corps (code, libelle, description)
SELECT 'AGENTS_EXECUTION', 'Corps des agents d''exécution',
       'Nom provisoire du corps de la catégorie I, à remplacer par le nom officiel.'
WHERE NOT EXISTS (SELECT 1 FROM corps WHERE code = 'AGENTS_EXECUTION');

UPDATE categorie
SET corps_id = (SELECT id FROM corps WHERE code = 'AGENTS_EXECUTION')
WHERE code = 'I'
  AND corps_id = (SELECT id FROM corps WHERE code = 'CONCEPTEURS');
