-- Le doctorat mène à la catégorie VII (décision du 22/12/2026), et non plus à
-- la VIII : la VII n'était atteinte par aucun diplôme. Seul le lien du niveau
-- change ; les agents et l'historique des reclassements ne sont pas modifiés.
UPDATE niveau_diplome n
SET categorie_id = (SELECT id FROM categorie WHERE code = 'VII')
WHERE n.libelle ILIKE 'doctorat%'
  AND n.categorie_id = (SELECT id FROM categorie WHERE code = 'VIII');
