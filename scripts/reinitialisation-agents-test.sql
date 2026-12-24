-- =====================================================================
-- RÉINITIALISATION POUR LES TESTS — rejouable, dates relatives à CURRENT_DATE.
--
-- Garde les agents liés à un compte de connexion, supprime tous les autres,
-- efface toutes les demandes, décisions, congés, départs, notifications et
-- activités, puis reconstruit une carrière complète pour chaque agent gardé
-- et ajoute 3 agents de test sans compte (hors du Service du Personnel).
--
-- Un compte ne fonctionne que si son agent est affecté au Service du
-- Personnel (service 2) : les agents des comptes y restent. Les tests qui
-- font quitter le service (mutation ailleurs, retraite, départ) se font sur
-- les agents de test.
--
-- SAUVEGARDE pg_dump AVANT. Usage : psql -d assistant_rh -f ce_fichier
-- =====================================================================
\set ON_ERROR_STOP on
BEGIN;

-- ---------------------------------------------------------------------
-- 0. Ardoise propre : tout ce qui dépend d'une demande, d'une décision ou
--    d'une action passée.
-- ---------------------------------------------------------------------
DELETE FROM operation_piece;
DELETE FROM piece_scannee;
DELETE FROM operation_rh;
DELETE FROM conge;
DELETE FROM document;
DELETE FROM decision_programmee;
DELETE FROM notification;
DELETE FROM message_agent;
DELETE FROM plan_releve;
DELETE FROM depart_agent;
DELETE FROM reclassement;
DELETE FROM avancement;
DELETE FROM activite;
DELETE FROM requete_idempotente;

-- ---------------------------------------------------------------------
-- 1. Les agents sans compte disparaissent (agents de test compris : ils
--    sont recréés plus bas).
-- ---------------------------------------------------------------------
CREATE TEMP TABLE supprimes AS SELECT id FROM employe WHERE user_id IS NULL;
DELETE FROM employe_diplome WHERE employe_id IN (SELECT id FROM supprimes);
DELETE FROM employe_langue WHERE employe_id IN (SELECT id FROM supprimes);
DELETE FROM employe_competence WHERE employe_id IN (SELECT id FROM supprimes);
DELETE FROM employe_formation WHERE employe_id IN (SELECT id FROM supprimes);
DELETE FROM historique_carriere WHERE employe_id IN (SELECT id FROM supprimes);
DELETE FROM affectation WHERE employe_id IN (SELECT id FROM supprimes);
DELETE FROM employe WHERE id IN (SELECT id FROM supprimes);

-- ---------------------------------------------------------------------
-- 2. Le profil voulu pour chaque agent : son échelon actuel, depuis quand,
--    sa catégorie, son type d'emploi et son poste. La date d'embauche et
--    toute la carrière se déduisent en remontant les durées minimales.
-- ---------------------------------------------------------------------
CREATE TEMP TABLE profil (
    matricule TEXT PRIMARY KEY,
    echelon_code TEXT NOT NULL,      -- échelon actuel
    depuis DATE NOT NULL,            -- début de l'échelon actuel
    categorie_id INTEGER NOT NULL,
    type_emploi_id INTEGER NOT NULL,
    poste_id INTEGER NOT NULL,
    scenario TEXT NOT NULL
);

-- Les agents des comptes (matricules actuels), tous au Service du Personnel.
--   poste 5  Chef de service       : Lova
--   poste 8  Gestionnaire de dossiers (4 places) : Faly, Josette, Andry, Jo  -> complet
--   poste 9  Assistant RH (3 places)              : Fara, Marie, Tahina      -> complet
--   poste 10 Agent administratif (5 places)       : Tiana
--   poste 7  Gestionnaire RH (4 places)           : libre (mutation possible)
INSERT INTO profil
SELECT e.matricule, v.echelon_code, v.depuis, v.categorie_id, v.type_emploi_id, v.poste_id, v.scenario
FROM (VALUES
    (4,  '1C3E',  (CURRENT_DATE - interval '3 years' + interval '25 days')::date, 6, 1, 5,
         'Ancienneté atteinte dans 25 jours : décision d''avancement à programmer, alerte « dans un mois »'),
    (5,  '1C1E',  (CURRENT_DATE - interval '2 years' - interval '30 days')::date, 5, 1, 8,
         'Avancement d''échelon possible aujourd''hui (1C1E vers 1C2E) ; mutation vers le poste libre « Gestionnaire RH »'),
    (6,  '2C2E',  (CURRENT_DATE - interval '1 year')::date, 4, 1, 8,
         'Reclassement : Master (catégorie VI) pour une catégorie IV ; avancement pas encore possible (refus daté)'),
    (7,  '2C3E',  (CURRENT_DATE - interval '3 years' - interval '20 days')::date, 4, 1, 8,
         'Passage de classe possible aujourd''hui (2e classe vers 1re classe) ; échange de postes avec Marie (deux postes complets)'),
    (8,  '3C3E',  (CURRENT_DATE - interval '1 year')::date, 3, 1, 9,
         'Reclassement : Licence (catégorie V) pour une catégorie III'),
    (9,  '2C1E',  (CURRENT_DATE - interval '2 years' - interval '10 days')::date, 3, 1, 9,
         'Avancement d''échelon possible aujourd''hui ; aucun reclassement nécessaire (Baccalauréat, catégorie III) ; échange de postes avec Andry'),
    (25, '3C2E',  (CURRENT_DATE - interval '2 years' + interval '20 days')::date, 3, 1, 9,
         'Ancienneté atteinte dans 20 jours ; reclassement : Licence pour une catégorie III'),
    (27, 'ST01E', (CURRENT_DATE - interval '1 year' - interval '30 days')::date, 3, 6, 10,
         'Stagiaire : titularisation possible aujourd''hui'),
    (30, '3C3E',  (CURRENT_DATE - interval '1 year')::date, 5, 1, 8,
         'Congés (solde, demande, chevauchement refusé) ; avancement pas encore possible')
) AS v(employe_id, echelon_code, depuis, categorie_id, type_emploi_id, poste_id, scenario)
JOIN employe e ON e.id = v.employe_id;

-- Les 3 agents de test, sans compte, hors du Service du Personnel.
INSERT INTO employe (matricule, nom, prenom, sexe, adresse, cin, telephone, date_naissance, lieu_naissance,
                     date_embauche, type_emploi_id, categorie_id, situation_matrimoniale, nombre_enfants)
VALUES
    ('TEST-001', 'RANDRIAMAMPIONONA', 'Hery', 'M', 'Lot II M 45 Antsahavola, Antananarivo', '101211000001',
     '0341100001', DATE '1972-04-12', 'Antsirabe', CURRENT_DATE, 1, 5, 'MARIE', 3),
    ('TEST-002', 'RAZAFINDRAKOTO', 'Voahangy', 'F', 'Lot IVG 12 Isotry, Antananarivo', '201211000002',
     '0341100002', DATE '1975-09-03', 'Fianarantsoa', CURRENT_DATE, 1, 4, 'MARIE', 2),
    ('TEST-003', 'RAKOTOMALALA', 'Fidy', 'M', 'Lot 67 Ambohipo, Antananarivo', '101211000003',
     '0341100003', DATE '1994-01-22', 'Antananarivo', CURRENT_DATE, 2, 3, 'CELIBATAIRE', 0);

INSERT INTO profil VALUES
    ('TEST-001', 'PC3E', (CURRENT_DATE - interval '1 year')::date, 5, 1, 16,
     'Retraite possible aujourd''hui (26 ans de service) ; mutation vers un autre service ; départ'),
    ('TEST-002', 'PC2E', (CURRENT_DATE - interval '1 year' - interval '8 months')::date, 4, 1, 25,
     'Retraite possible dans 4 mois (alerte « retraite proche », demande à date future)'),
    ('TEST-003', 'A13E', (CURRENT_DATE - interval '1 year')::date, 3, 2, 3,
     'Agent contractuel : départ en fin de contrat, démission ; avancement d''échelon pas encore possible');

-- Le parcours de chaque agent : les échelons dans l'ordre, jusqu'à l'échelon actuel.
CREATE TEMP TABLE chemin AS
WITH echelons AS (
    SELECT ec.id AS echelon_id, ec.code, COALESCE(ec.duree_min, 0) AS duree, cl.parcours_id,
           row_number() OVER (PARTITION BY cl.parcours_id ORDER BY cl.ordre, ec.ordre) AS rang
    FROM echelon ec JOIN classe cl ON cl.id = ec.classe_id
)
SELECT e.id AS employe_id, p.categorie_id, x.echelon_id, x.rang, x.duree,
       -- début de chaque échelon : début de l'actuel moins les durées des échelons entre les deux
       (p.depuis - make_interval(years => COALESCE(SUM(x.duree) OVER (
            PARTITION BY e.id ORDER BY x.rang ROWS BETWEEN CURRENT ROW AND UNBOUNDED FOLLOWING), 0)::int
            - COALESCE(actuel.duree, 0)))::date AS debut,
       x.rang = actuel.rang AS est_actuel
FROM profil p
JOIN employe e ON e.matricule = p.matricule
JOIN echelons actuel ON actuel.code = p.echelon_code
JOIN echelons x ON x.parcours_id = actuel.parcours_id AND x.rang <= actuel.rang;

CREATE TEMP TABLE periode AS
SELECT employe_id, categorie_id, echelon_id, debut,
       CASE WHEN est_actuel THEN NULL
            ELSE (LEAD(debut) OVER (PARTITION BY employe_id ORDER BY rang) - 1) END AS fin
FROM chemin;

-- Fiche de l'agent : embauche au début du premier échelon, catégorie, type d'emploi.
UPDATE employe e
SET date_embauche = (SELECT min(debut) FROM periode pe WHERE pe.employe_id = e.id),
    categorie_id = p.categorie_id,
    type_emploi_id = p.type_emploi_id,
    date_retraite = NULL
FROM profil p
WHERE p.matricule = e.matricule;

-- Carrière et affectation reconstruites.
DELETE FROM historique_carriere WHERE employe_id IN (SELECT id FROM employe);
INSERT INTO historique_carriere (employe_id, date_debut, date_fin, echelon_id, categorie_id)
SELECT employe_id, debut, fin, echelon_id, categorie_id FROM periode ORDER BY employe_id, debut;

DELETE FROM affectation WHERE employe_id IN (SELECT id FROM employe);
INSERT INTO affectation (employe_id, poste_id, service_id, date_debut, reference_acte)
SELECT e.id, p.poste_id, po.service_id, e.date_embauche, 'Réinitialisation pour les tests'
FROM profil p
JOIN employe e ON e.matricule = p.matricule
JOIN poste po ON po.id = p.poste_id;

-- ---------------------------------------------------------------------
-- 3. Diplômes : le diplôme principal décide du reclassement.
-- ---------------------------------------------------------------------
-- Marie : Baccalauréat seul (aucun reclassement nécessaire).
DELETE FROM employe_diplome WHERE employe_id = 9 AND niveau_id <> 5;
UPDATE employe_diplome SET principal = true WHERE employe_id = 9 AND niveau_id = 5;

-- Jo, Tiana et les agents de test : leurs diplômes.
DELETE FROM employe_diplome
WHERE employe_id IN (SELECT id FROM employe WHERE id IN (27, 30) OR matricule LIKE 'TEST-%');
INSERT INTO employe_diplome (employe_id, date_obtention, numero_diplome, principal, niveau_id, domaine_id, etablissement_id, mention_id)
SELECT e.id, v.obtention, v.numero, v.principal, v.niveau_id, v.domaine_id, v.etablissement_id, 1
FROM (VALUES
    (30,   NULL,       DATE '2020-07-24', 'BAC-2020-0300', false, 5, 3, 4),
    (30,   NULL,       DATE '2023-12-15', 'LIC-2023-0300', true,  3, 5, 10),
    (27,   NULL,       DATE '2013-07-19', 'BAC-2013-0270', true,  5, 3, 5),
    (NULL, 'TEST-001', DATE '1990-07-20', 'BAC-1990-0001', false, 5, 3, 4),
    (NULL, 'TEST-001', DATE '1995-12-15', 'LIC-1995-0001', true,  3, 6, 10),
    (NULL, 'TEST-002', DATE '1993-07-23', 'BAC-1993-0002', false, 5, 3, 5),
    (NULL, 'TEST-002', DATE '1996-12-13', 'B2-1996-0002',  true,  4, 4, 11),
    (NULL, 'TEST-003', DATE '2012-07-20', 'BAC-2012-0003', true,  5, 3, 4)
) AS v(employe_id, matricule, obtention, numero, principal, niveau_id, domaine_id, etablissement_id)
JOIN employe e ON e.id = v.employe_id OR e.matricule = v.matricule;

-- Langues des agents de test.
INSERT INTO employe_langue (employe_id, langue, niveau)
SELECT e.id, l.langue, l.niveau
FROM employe e
CROSS JOIN (VALUES ('Malagasy', 'MATERNELLE'), ('Français', 'COURANT')) AS l(langue, niveau)
WHERE e.matricule LIKE 'TEST-%';

-- ---------------------------------------------------------------------
-- 4. La liste des scénarios, pour le guide de test.
-- ---------------------------------------------------------------------
DROP TABLE IF EXISTS demo_scenario;
CREATE TABLE demo_scenario (scenario TEXT NOT NULL, employe_id INTEGER, poste_id INTEGER, detail TEXT);
INSERT INTO demo_scenario (scenario, employe_id, poste_id, detail)
SELECT 'TEST', e.id, p.poste_id, p.scenario FROM profil p JOIN employe e ON e.matricule = p.matricule;


-- ---------------------------------------------------------------------
-- 5. Le Directeur Général de la DGBF (agent sans compte) et son parcours.
-- ---------------------------------------------------------------------
\ir directeur-general.sql

-- ---------------------------------------------------------------------
-- 6. Les adresses : un quartier d'Antananarivo ou des environs.
-- ---------------------------------------------------------------------
\ir adresses-agents-antananarivo.sql

COMMIT;
