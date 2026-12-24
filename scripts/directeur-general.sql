-- =====================================================================
-- LE DIRECTEUR GÉNÉRAL DE LA DGBF — agent fictif, rejouable.
--
-- Il faut d'abord la migration V20261224_02 (poste du Directeur Général).
-- Le script crée l'agent s'il n'existe pas, puis refait tout son parcours :
-- embauche en 2003 (Master, catégorie VI), doctorat en 2010 et reclassement
-- en catégorie VII, puis chef de division, chef de service, directeur et
-- Directeur Général depuis 2022. Il ne touche pas aux autres agents.
--
-- Aussi appelé à la fin de reinitialisation-agents-test.sql.
-- SAUVEGARDE pg_dump AVANT. Usage seul : psql -1 -d assistant_rh -f ce_fichier
-- =====================================================================
\set ON_ERROR_STOP on

INSERT INTO employe (matricule, nom, prenom, sexe, adresse, cin, telephone, date_naissance, lieu_naissance,
                     date_embauche, type_emploi_id, categorie_id, situation_matrimoniale, nombre_enfants)
SELECT 'MEF-DG-001', 'RANDRIANARISOA', 'Tojo', 'M', 'Lot IVJ 18 Ambohijatovo, Antananarivo', '101211000010',
       '0341100010', DATE '1974-05-18', 'Antananarivo', DATE '2003-03-03', 1, 7, 'MARIE', 3
WHERE NOT EXISTS (SELECT 1 FROM employe WHERE matricule = 'MEF-DG-001');

UPDATE employe
SET date_embauche = DATE '2003-03-03', type_emploi_id = 1, categorie_id = 7, date_retraite = NULL
WHERE matricule = 'MEF-DG-001';

DELETE FROM depart_agent WHERE employe_id = (SELECT id FROM employe WHERE matricule = 'MEF-DG-001');

-- ---------------------------------------------------------------------
-- 1. Sa carrière : les échelons du parcours des fonctionnaires, aux durées
--    minimales. Catégorie VI à l'embauche, VII depuis le 01/04/2011.
-- ---------------------------------------------------------------------
DELETE FROM historique_carriere WHERE employe_id = (SELECT id FROM employe WHERE matricule = 'MEF-DG-001');
INSERT INTO historique_carriere (employe_id, date_debut, date_fin, echelon_id, categorie_id)
SELECT e.id, v.debut, v.fin, ec.id, c.id
FROM (VALUES
    ('3C1E', DATE '2003-03-03', DATE '2005-03-02', 'VI'),
    ('3C2E', DATE '2005-03-03', DATE '2007-03-02', 'VI'),
    ('3C3E', DATE '2007-03-03', DATE '2010-03-02', 'VI'),
    ('2C1E', DATE '2010-03-03', DATE '2011-03-31', 'VI'),
    ('2C1E', DATE '2011-04-01', DATE '2012-03-02', 'VII'),   -- reclassement après le doctorat
    ('2C2E', DATE '2012-03-03', DATE '2014-03-02', 'VII'),
    ('2C3E', DATE '2014-03-03', DATE '2017-03-02', 'VII'),
    ('1C1E', DATE '2017-03-03', DATE '2019-03-02', 'VII'),
    ('1C2E', DATE '2019-03-03', DATE '2021-03-02', 'VII'),
    ('1C3E', DATE '2021-03-03', DATE '2024-03-02', 'VII'),
    ('PC1E', DATE '2024-03-03', DATE '2026-03-02', 'VII'),
    ('PC2E', DATE '2026-03-03', NULL::date,        'VII')
) AS v(echelon, debut, fin, categorie)
JOIN employe e ON e.matricule = 'MEF-DG-001'
JOIN echelon ec ON ec.code = v.echelon
JOIN classe cl ON cl.id = ec.classe_id
JOIN parcours pa ON pa.id = cl.parcours_id AND pa.code = 'FONCTIONNAIRE'
JOIN categorie c ON c.code = v.categorie
ORDER BY v.debut;

-- ---------------------------------------------------------------------
-- 2. Ses postes, tous au Service du Budget puis à la tête des structures.
-- ---------------------------------------------------------------------
DELETE FROM affectation WHERE employe_id = (SELECT id FROM employe WHERE matricule = 'MEF-DG-001');
INSERT INTO affectation (employe_id, poste_id, service_id, date_debut, date_fin, reference_acte)
SELECT e.id, p.id, p.service_id, v.debut, v.fin, v.acte
FROM (VALUES
    ('GESTIONNAIRE', DATE '2003-03-03', DATE '2008-06-30', 'Arrêté de recrutement n° 0412/2003'),
    ('CHEF_DIVISION', DATE '2008-07-01', DATE '2013-01-01', 'Arrêté de nomination n° 1187/2008'),
    ('CHEF_SERVICE', DATE '2013-01-02', DATE '2018-01-02', 'Arrêté de nomination n° 0056/2013'),
    ('DIRECTEUR', DATE '2018-01-03', DATE '2022-01-02', 'Décret de nomination n° 2018-021'),
    ('DIRECTEUR_GENERAL', DATE '2022-01-03', NULL::date, 'Décret de nomination n° 2022-004')
) AS v(etape, debut, fin, acte)
JOIN employe e ON e.matricule = 'MEF-DG-001'
JOIN poste p ON p.id = CASE v.etape
    WHEN 'GESTIONNAIRE' THEN (SELECT po.id FROM poste po JOIN service s ON s.id = po.service_id
                              WHERE s.code = 'SBUD' AND po.intitule = 'Gestionnaire budgétaire' LIMIT 1)
    WHEN 'CHEF_DIVISION' THEN (SELECT dv.responsable_poste_id FROM division dv JOIN service s ON s.id = dv.service_id
                               WHERE s.code = 'SBUD' ORDER BY dv.id LIMIT 1)
    WHEN 'CHEF_SERVICE' THEN (SELECT responsable_poste_id FROM service WHERE code = 'SBUD')
    WHEN 'DIRECTEUR' THEN (SELECT d.responsable_poste_id FROM direction d
                           JOIN service s ON s.direction_id = d.id WHERE s.code = 'SBUD')
    WHEN 'DIRECTEUR_GENERAL' THEN (SELECT responsable_poste_id FROM organisation WHERE id = 1)
END
ORDER BY v.debut;

-- ---------------------------------------------------------------------
-- 3. Ses diplômes (le doctorat est le principal) et ses langues.
-- ---------------------------------------------------------------------
DELETE FROM employe_diplome WHERE employe_id = (SELECT id FROM employe WHERE matricule = 'MEF-DG-001');
INSERT INTO employe_diplome (employe_id, date_obtention, numero_diplome, principal, niveau_id, domaine_id, etablissement_id, mention_id)
SELECT e.id, v.obtention, v.numero, v.principal, n.id, d.id, et.id, m.id
FROM (VALUES
    (DATE '1992-07-24', 'BAC-1992-0010', false, 'BACCALAUREAT', 'Enseignement général', 'Lycée Moderne d''Antananarivo', 'Bien'),
    (DATE '1996-12-13', 'LIC-1996-0010', false, 'LICENCE', 'Économie', 'Université d''Antananarivo', 'Bien'),
    (DATE '1998-12-18', 'MAS-1998-0010', false, 'MASTER', 'Finance', 'Université d''Antananarivo', 'Très Bien'),
    (DATE '2010-11-26', 'DOC-2010-0010', true,  'DOCTORAT', 'Économie', 'Université d''Antananarivo', 'Très Bien')
) AS v(obtention, numero, principal, niveau, domaine, etablissement, mention)
JOIN employe e ON e.matricule = 'MEF-DG-001'
JOIN niveau_diplome n ON n.code = v.niveau
JOIN domaine_etude d ON d.libelle = v.domaine
JOIN etablissement et ON et.nom = v.etablissement
JOIN mention m ON m.libelle = v.mention;

DELETE FROM employe_langue WHERE employe_id = (SELECT id FROM employe WHERE matricule = 'MEF-DG-001');
INSERT INTO employe_langue (employe_id, langue, niveau)
SELECT e.id, l.langue, l.niveau
FROM employe e
CROSS JOIN (VALUES ('Malagasy', 'MATERNELLE'), ('Français', 'COURANT'), ('Anglais', 'COURANT')) AS l(langue, niveau)
WHERE e.matricule = 'MEF-DG-001';
