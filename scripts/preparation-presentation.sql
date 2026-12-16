-- =====================================================================
-- PRÉPARATION PRÉSENTATION — données de démonstration, rejouables.
--
-- But : que CHAQUE fonctionnalité soit démontrable le jour même.
-- Toutes les dates sont calculées par rapport à CURRENT_DATE : le script
-- se rejoue avant chaque présentation (sauvegarde pg_dump avant !).
-- Les agents retenus pour chaque scénario sont listés à la fin
-- (table demo_scenario), pour écrire le guide de démonstration.
--
-- Après ce script : scripts/preparation-presentation.py crée les
-- demandes et une décision programmée (par l'API, avec leurs PDF).
-- Les notifications (rappels compris) se recalculent ensuite : redémarrer
-- l'API, ou attendre son passage horaire (à la 5e minute de chaque heure).
-- =====================================================================
\set ON_ERROR_STOP on
BEGIN;

DROP TABLE IF EXISTS demo_scenario;
CREATE TABLE demo_scenario (scenario TEXT NOT NULL, employe_id INTEGER, poste_id INTEGER, detail TEXT);

-- Les décisions programmées d'une présentation précédente ne s'appliqueront pas.
UPDATE decision_programmee SET statut = 'ANNULEE', motif = 'Préparation présentation', traitee_le = now()
WHERE statut = 'PROGRAMMEE';

-- Agents qu'on peut librement modifier : en activité, sans compte de connexion,
-- sans poste de responsable (chefs et directeurs gardent leur histoire).
CREATE TEMP VIEW modifiable AS
SELECT e.id, e.matricule, e.date_embauche, te.nom AS type_emploi
FROM employe e
JOIN type_emploi te ON te.id = e.type_emploi_id
WHERE agent_en_activite(e.id)
  AND e.user_id IS NULL
  AND NOT EXISTS (SELECT 1 FROM affectation a JOIN responsabilite r ON r.poste_id = a.poste_id
                  WHERE a.employe_id = e.id AND a.date_fin IS NULL);

-- ---------------------------------------------------------------------
-- 0. Ardoise propre : demandes, notifications, e-mails, plans de relève.
-- ---------------------------------------------------------------------
-- Le départ fabriqué par la préparation précédente (demande « impossible ») est annulé :
-- l'agent reprend son affectation et sa période de carrière.
CREATE TEMP TABLE depart_demo AS
SELECT employe_id FROM depart_agent WHERE observation LIKE '%(démonstration)';
UPDATE affectation a SET date_fin = NULL
WHERE a.id IN (SELECT DISTINCT ON (employe_id) id FROM affectation
               WHERE employe_id IN (SELECT employe_id FROM depart_demo) ORDER BY employe_id, date_debut DESC, id DESC);
UPDATE historique_carriere h SET date_fin = NULL
WHERE h.id IN (SELECT DISTINCT ON (employe_id) id FROM historique_carriere
               WHERE employe_id IN (SELECT employe_id FROM depart_demo) ORDER BY employe_id, date_debut DESC, id DESC);
DELETE FROM depart_agent WHERE employe_id IN (SELECT employe_id FROM depart_demo);
UPDATE conge SET document_id = NULL WHERE document_id IS NOT NULL;
DELETE FROM piece_scannee WHERE cible_type = 'DOCUMENT';
DELETE FROM document;
DELETE FROM notification;
DELETE FROM message_agent;
DELETE FROM plan_releve;
-- Les congés en cours ou à venir posés pour une démo précédente.
DELETE FROM conge WHERE date_fin >= CURRENT_DATE - 30 AND document_id IS NULL;

-- ---------------------------------------------------------------------
-- 1. Noms de test remplacés par des noms plausibles.
-- ---------------------------------------------------------------------
UPDATE employe SET nom = 'RAZAFY' WHERE nom = 'RAZAFYii';
UPDATE employe SET nom = 'RAKOTONIRINA', prenom = 'Tiana', matricule = 'SPERS-008'
WHERE matricule = 'TEST-INS-001';

-- ---------------------------------------------------------------------
-- 2. Avancement d'échelon prêt aujourd'hui (3 agents) : l'ancienneté
--    dans l'échelon dépasse la durée minimale de quelques semaines.
-- ---------------------------------------------------------------------
CREATE TEMP TABLE choix_avancement AS
SELECT m.id AS employe_id, h.id AS historique_id, ec.duree_min, ec.code,
       (SELECT max(ec2.ordre) FROM echelon ec2 WHERE ec2.classe_id = ec.classe_id) AS dernier_ordre, ec.ordre,
       (SELECT h0.id FROM historique_carriere h0 WHERE h0.employe_id = m.id AND h0.id <> h.id
        ORDER BY h0.date_debut DESC LIMIT 1) AS precedent_id,
       (SELECT h0.date_debut FROM historique_carriere h0 WHERE h0.employe_id = m.id AND h0.id <> h.id
        ORDER BY h0.date_debut DESC LIMIT 1) AS precedent_debut,
       m.date_embauche
FROM modifiable m
JOIN historique_carriere h ON h.employe_id = m.id AND h.date_fin IS NULL
JOIN echelon ec ON ec.id = h.echelon_id
WHERE m.type_emploi = 'Fonctionnaire'
  AND ec.duree_min IS NOT NULL
  -- Rien d'enregistré qui dépende de la date de cette période.
  AND NOT EXISTS (SELECT 1 FROM avancement av WHERE av.situation_apres_id = h.id OR av.situation_avant_id = h.id)
  AND NOT EXISTS (SELECT 1 FROM reclassement rc WHERE rc.employe_id = m.id);

-- La nouvelle date de début : durée minimale + quelques semaines, sans passer
-- avant l'embauche ni avant la période précédente.
CREATE TEMP TABLE avancement_retenu AS
SELECT c.*, row_number() OVER (ORDER BY c.employe_id) AS rang
FROM choix_avancement c
WHERE c.ordre < c.dernier_ordre
  AND CURRENT_DATE - make_interval(years => c.duree_min) - interval '60 days' > c.date_embauche
  AND (c.precedent_debut IS NULL
       OR CURRENT_DATE - make_interval(years => c.duree_min) - interval '60 days' > c.precedent_debut + interval '30 days')
ORDER BY c.employe_id
LIMIT 3;

-- Passage de classe : dernier échelon d'une classe, ancienneté atteinte (1 agent).
CREATE TEMP TABLE classe_retenue AS
SELECT c.*, 0 AS rang
FROM choix_avancement c
WHERE c.ordre = c.dernier_ordre
  -- Une classe suivante existe dans le même parcours.
  AND EXISTS (SELECT 1 FROM historique_carriere hx
              JOIN echelon ecx ON ecx.id = hx.echelon_id
              JOIN classe cl ON cl.id = ecx.classe_id
              JOIN classe cl2 ON cl2.parcours_id = cl.parcours_id AND cl2.ordre > cl.ordre
              WHERE hx.id = c.historique_id)
  AND CURRENT_DATE - make_interval(years => c.duree_min) - interval '60 days' > c.date_embauche
  AND (c.precedent_debut IS NULL
       OR CURRENT_DATE - make_interval(years => c.duree_min) - interval '60 days' > c.precedent_debut + interval '30 days')
  AND c.employe_id NOT IN (SELECT employe_id FROM avancement_retenu)
ORDER BY c.employe_id
LIMIT 1;

-- Ancienneté atteinte dans le mois (alerte « dans un mois ») : 2 agents.
CREATE TEMP TABLE mois_retenu AS
SELECT c.*, row_number() OVER (ORDER BY c.employe_id DESC) AS rang
FROM choix_avancement c
WHERE c.ordre < c.dernier_ordre
  AND CURRENT_DATE - make_interval(years => c.duree_min) > c.date_embauche + interval '30 days'
  AND (c.precedent_debut IS NULL
       OR CURRENT_DATE - make_interval(years => c.duree_min) > c.precedent_debut + interval '60 days')
  AND c.employe_id NOT IN (SELECT employe_id FROM avancement_retenu UNION SELECT employe_id FROM classe_retenue)
ORDER BY c.employe_id DESC
LIMIT 2;

CREATE TEMP TABLE nouvelles_dates AS
SELECT employe_id, historique_id, precedent_id,
       (CURRENT_DATE - make_interval(years => duree_min) - make_interval(days => 20 + 15 * rang::int))::date AS debut,
       'AVANCEMENT_PRET' AS scenario, code
FROM avancement_retenu
UNION ALL
SELECT employe_id, historique_id, precedent_id,
       (CURRENT_DATE - make_interval(years => duree_min) - interval '25 days')::date, 'AVANCEMENT_CLASSE', code
FROM classe_retenue
UNION ALL
SELECT employe_id, historique_id, precedent_id,
       (CURRENT_DATE - make_interval(years => duree_min) + make_interval(days => 6 + 10 * rang::int))::date, 'ANCIENNETE_DANS_LE_MOIS', code
FROM mois_retenu;

UPDATE historique_carriere h SET date_fin = n.debut - 1
FROM nouvelles_dates n WHERE h.id = n.precedent_id;
UPDATE historique_carriere h SET date_debut = n.debut
FROM nouvelles_dates n WHERE h.id = n.historique_id;
INSERT INTO demo_scenario (scenario, employe_id, detail)
SELECT scenario, employe_id, code || ' depuis le ' || to_char(debut, 'DD/MM/YYYY') FROM nouvelles_dates;

-- ---------------------------------------------------------------------
-- 3. Titularisation : 3 stagiaires prêts (plus d'un an de stage),
--    les autres en cours (de 2 à 10 mois) pour montrer le refus daté.
-- ---------------------------------------------------------------------
CREATE TEMP TABLE stagiaires AS
SELECT m.id AS employe_id, row_number() OVER (ORDER BY m.matricule) AS rang
FROM modifiable m
WHERE m.type_emploi = 'Stagiaire'
  AND (SELECT count(*) FROM historique_carriere h WHERE h.employe_id = m.id) = 1
  AND (SELECT count(*) FROM affectation a WHERE a.employe_id = m.id) = 1;

CREATE TEMP TABLE stage_dates AS
SELECT employe_id, rang,
       CASE WHEN rang <= 3 THEN (CURRENT_DATE - interval '1 year' - make_interval(days => 15 + 30 * rang::int))::date
            ELSE (CURRENT_DATE - make_interval(months => (2 * (rang::int - 3)) % 11 + 2))::date END AS debut
FROM stagiaires;

UPDATE employe e SET date_embauche = s.debut FROM stage_dates s WHERE e.id = s.employe_id;
UPDATE historique_carriere h SET date_debut = s.debut FROM stage_dates s WHERE h.employe_id = s.employe_id;
UPDATE affectation a SET date_debut = s.debut FROM stage_dates s WHERE a.employe_id = s.employe_id;
INSERT INTO demo_scenario (scenario, employe_id, detail)
SELECT CASE WHEN rang <= 3 THEN 'TITULARISATION_PRETE' ELSE 'TITULARISATION_PAS_ENCORE' END,
       employe_id, 'stage depuis le ' || to_char(debut, 'DD/MM/YYYY') FROM stage_dates;

-- ---------------------------------------------------------------------
-- 4. Un agent en congé en ce moment (fiche « En congé jusqu'au… »).
-- ---------------------------------------------------------------------
INSERT INTO conge (employe_id, date_debut, date_fin, jours)
SELECT m.id, CURRENT_DATE - 3, CURRENT_DATE + 8, 12
FROM modifiable m
WHERE m.type_emploi = 'Fonctionnaire'
  AND m.id NOT IN (SELECT employe_id FROM demo_scenario WHERE employe_id IS NOT NULL)
ORDER BY m.id DESC
LIMIT 1;
INSERT INTO demo_scenario (scenario, employe_id, detail)
SELECT 'EN_CONGE', employe_id, 'jusqu''au ' || to_char(date_fin, 'DD/MM/YYYY')
FROM conge WHERE date_debut = CURRENT_DATE - 3 AND date_fin = CURRENT_DATE + 8;

-- ---------------------------------------------------------------------
-- 5. Profils complémentaires : langues, compétences et formations pour
--    tous les agents en activité, selon leur service (questions multicritères).
-- ---------------------------------------------------------------------
INSERT INTO employe_langue (employe_id, langue, niveau)
SELECT e.id, 'Malagasy', 'MATERNELLE' FROM employe e
WHERE agent_en_activite(e.id) AND NOT EXISTS (SELECT 1 FROM employe_langue l WHERE l.employe_id = e.id AND l.langue = 'Malagasy');

INSERT INTO employe_langue (employe_id, langue, niveau)
SELECT e.id, 'Français', CASE WHEN e.categorie_id >= 4 THEN 'COURANT' ELSE 'INTERMEDIAIRE' END FROM employe e
WHERE agent_en_activite(e.id) AND NOT EXISTS (SELECT 1 FROM employe_langue l WHERE l.employe_id = e.id AND l.langue = 'Français');

INSERT INTO employe_langue (employe_id, langue, niveau)
SELECT e.id, 'Anglais', (ARRAY['NOTIONS', 'INTERMEDIAIRE', 'COURANT', 'COURANT'])[e.id % 4 + 1] FROM employe e
WHERE agent_en_activite(e.id) AND e.id % 3 = 0
  AND NOT EXISTS (SELECT 1 FROM employe_langue l WHERE l.employe_id = e.id AND l.langue = 'Anglais');

INSERT INTO employe_langue (employe_id, langue, niveau)
SELECT e.id, 'Allemand', 'INTERMEDIAIRE' FROM employe e
WHERE agent_en_activite(e.id) AND e.id % 11 = 0
  AND NOT EXISTS (SELECT 1 FROM employe_langue l WHERE l.employe_id = e.id AND l.langue = 'Allemand');

INSERT INTO employe_langue (employe_id, langue, niveau)
SELECT e.id, 'Chinois', 'NOTIONS' FROM employe e
WHERE agent_en_activite(e.id) AND e.id % 17 = 0
  AND NOT EXISTS (SELECT 1 FROM employe_langue l WHERE l.employe_id = e.id AND l.langue = 'Chinois');

-- Les compétences du métier de chaque service (deux par agent qui en a moins de deux).
CREATE TEMP TABLE competences_service (code TEXT, competences TEXT[]);
INSERT INTO competences_service VALUES
  ('SPERS', ARRAY['Gestion des carrières', 'Gestion des dossiers du personnel', 'Droit de la fonction publique', 'Systèmes d''information RH', 'Paie']),
  ('SJUR', ARRAY['Rédaction juridique', 'Contentieux administratif', 'Droit des marchés publics', 'Veille juridique']),
  ('SINFRA', ARRAY['Administration réseau', 'Cybersécurité', 'Support utilisateurs', 'Linux']),
  ('SDEV', ARRAY['Python', 'Bases de données PostgreSQL', 'Développement web React', 'Tests logiciels']),
  ('SCOMPT', ARRAY['Comptabilité publique', 'Excel avancé', 'Rapprochement bancaire', 'Contrôle des engagements']),
  ('SBUD', ARRAY['Préparation budgétaire', 'Excel avancé', 'Analyse financière', 'Finances publiques']),
  ('SAG', ARRAY['Gestion du courrier', 'Logistique', 'Gestion du patrimoine', 'Archivage']),
  ('SFORM', ARRAY['Ingénierie de formation', 'Animation de formations', 'Évaluation des compétences']),
  ('SAUDIT', ARRAY['Audit interne', 'Contrôle de gestion', 'Analyse financière', 'Gestion des risques']),
  ('SCOM', ARRAY['Communication institutionnelle', 'Rédaction web', 'Relations presse', 'Réseaux sociaux']);

INSERT INTO employe_competence (employe_id, libelle)
SELECT x.employe_id, x.libelle FROM (
  SELECT e.id AS employe_id,
         cs.competences[(e.id + n) % array_length(cs.competences, 1) + 1] AS libelle
  FROM employe e
  JOIN affectation a ON a.employe_id = e.id AND a.date_fin IS NULL
  JOIN service s ON s.id = a.service_id
  JOIN competences_service cs ON cs.code = s.code
  CROSS JOIN generate_series(0, 1) AS n
  WHERE agent_en_activite(e.id)
    AND (SELECT count(*) FROM employe_competence c WHERE c.employe_id = e.id) < 2
) x
WHERE NOT EXISTS (SELECT 1 FROM employe_competence c WHERE c.employe_id = x.employe_id AND c.libelle = x.libelle)
GROUP BY x.employe_id, x.libelle;

-- Les chefs et directeurs savent encadrer.
INSERT INTO employe_competence (employe_id, libelle)
SELECT DISTINCT a.employe_id, 'Management d''équipe'
FROM affectation a JOIN responsabilite r ON r.poste_id = a.poste_id
WHERE a.date_fin IS NULL
  AND NOT EXISTS (SELECT 1 FROM employe_competence c WHERE c.employe_id = a.employe_id AND c.libelle = 'Management d''équipe');

-- Une formation pour un agent sur quatre.
INSERT INTO employe_formation (employe_id, intitule, organisme, annee, duree_jours)
SELECT e.id,
       (ARRAY['Management public', 'Finances publiques', 'Excel avancé', 'Rédaction administrative',
              'Gestion axée sur les résultats', 'Cybersécurité de base', 'Passation des marchés publics'])[e.id % 7 + 1],
       (ARRAY['ENAM', 'CNFPT', 'INSCAE', 'Université d''Antananarivo'])[e.id % 4 + 1],
       2016 + e.id % 9, 3 + e.id % 18
FROM employe e
WHERE agent_en_activite(e.id) AND e.id % 4 = 0
  AND NOT EXISTS (SELECT 1 FROM employe_formation f WHERE f.employe_id = e.id);

-- ---------------------------------------------------------------------
-- 6. Gestion des postes : deux places libres de plus pour l'ajout d'agent,
--    et deux plans de relève (un en préparation, un prêt).
-- ---------------------------------------------------------------------
WITH complets AS (
  SELECT p.id, s.code,
         row_number() OVER (PARTITION BY s.code ORDER BY p.id) AS rang
  FROM poste p JOIN service s ON s.id = p.service_id
  WHERE p.division_id IS NOT NULL
    AND NOT EXISTS (SELECT 1 FROM responsabilite r WHERE r.poste_id = p.id)
    AND s.code IN ('SDEV', 'SPERS')
    AND (SELECT count(*) FROM affectation a WHERE a.poste_id = p.id AND a.date_fin IS NULL) >= p.nombre_places
)
UPDATE poste p SET nombre_places = p.nombre_places + 1
FROM complets c WHERE p.id = c.id AND c.rang = 1;
INSERT INTO demo_scenario (scenario, poste_id, detail)
SELECT 'POSTE_LIBRE', p.id, p.intitule || ' · ' || coalesce(dv.nom, s.nom)
FROM poste p JOIN service s ON s.id = p.service_id LEFT JOIN division dv ON dv.id = p.division_id
WHERE p.nombre_places > (SELECT count(*) FROM affectation a WHERE a.poste_id = p.id AND a.date_fin IS NULL);

-- Relève : le poste d'un agent qui part bientôt à la retraite, et un successeur
-- de la même division (fonctionnaire, sans poste de chef).
INSERT INTO plan_releve (poste_id, successeur_id, statut, note, designe_par)
SELECT x.poste_id, x.successeur_id, x.statut, x.note, 5 FROM (
  SELECT a.poste_id,
         (SELECT m.id FROM modifiable m JOIN affectation a2 ON a2.employe_id = m.id AND a2.date_fin IS NULL
          JOIN poste p2 ON p2.id = a2.poste_id
          WHERE p2.service_id = p.service_id AND m.type_emploi = 'Fonctionnaire' AND m.id <> e.id
          ORDER BY m.date_embauche LIMIT 1) AS successeur_id,
         CASE WHEN row_number() OVER (ORDER BY e.date_embauche) = 1 THEN 'EN_PREPARATION' ELSE 'PRET' END AS statut,
         CASE WHEN row_number() OVER (ORDER BY e.date_embauche) = 1
              THEN 'Passation en binôme à partir du mois prochain.'
              ELSE 'Formé au poste, prêt à le reprendre.' END AS note
  FROM employe e
  JOIN affectation a ON a.employe_id = e.id AND a.date_fin IS NULL
  JOIN poste p ON p.id = a.poste_id
  WHERE agent_en_activite(e.id)
    AND e.date_embauche BETWEEN CURRENT_DATE - interval '25 years' AND CURRENT_DATE - interval '21 years'
    AND NOT EXISTS (SELECT 1 FROM responsabilite r WHERE r.poste_id = p.id)
  ORDER BY e.date_embauche
  LIMIT 2
) x WHERE x.successeur_id IS NOT NULL;
INSERT INTO demo_scenario (scenario, employe_id, poste_id, detail)
SELECT 'RELEVE_' || statut, successeur_id, poste_id, note FROM plan_releve;

-- ---------------------------------------------------------------------
-- 7. Ce que la démo montre sans modification (relevé pour le guide).
-- ---------------------------------------------------------------------
INSERT INTO demo_scenario (scenario, employe_id, detail)
WITH meilleur AS (
  SELECT DISTINCT ON (ed.employe_id) ed.employe_id, n.categorie_id, n.libelle
  FROM employe_diplome ed JOIN niveau_diplome n ON n.id = ed.niveau_id
  ORDER BY ed.employe_id, n.ordre_academique DESC, ed.date_obtention DESC)
SELECT 'RECLASSEMENT_POSSIBLE', e.id, m.libelle || ' : catégorie ' || c.code || ' → ' || cm.code
FROM employe e JOIN meilleur m ON m.employe_id = e.id
JOIN categorie c ON c.id = e.categorie_id JOIN categorie cm ON cm.id = m.categorie_id
WHERE agent_en_activite(e.id) AND m.categorie_id > e.categorie_id
ORDER BY e.id LIMIT 4;

INSERT INTO demo_scenario (scenario, employe_id, detail)
SELECT CASE WHEN e.date_embauche <= CURRENT_DATE - interval '25 years' THEN 'RETRAITE_POSSIBLE' ELSE 'RETRAITE_PROCHE' END,
       e.id, 'embauché le ' || to_char(e.date_embauche, 'DD/MM/YYYY')
FROM employe e
WHERE agent_en_activite(e.id) AND e.date_embauche <= CURRENT_DATE - interval '24 years 6 months'
ORDER BY e.date_embauche;

INSERT INTO demo_scenario (scenario, employe_id, detail)
SELECT 'DOSSIER_INCOMPLET', e.id, NULL FROM employe e
WHERE agent_en_activite(e.id) AND (NULLIF(BTRIM(e.photo), '') IS NULL OR NULLIF(BTRIM(e.telephone), '') IS NULL)
ORDER BY e.id LIMIT 3;

DROP VIEW modifiable;
COMMIT;

-- Le relevé des scénarios, pour le guide.
SELECT d.scenario, e.matricule, concat_ws(' ', e.prenom, e.nom) AS agent, p.intitule AS poste, d.detail
FROM demo_scenario d
LEFT JOIN employe e ON e.id = d.employe_id
LEFT JOIN poste p ON p.id = d.poste_id
ORDER BY d.scenario, e.matricule;
