-- Divisions des services, chefs de division et directeurs (données FICTIVES).
--
-- À passer une seule fois, après la migration V20261125_01__divisions.sql :
--   1. deux divisions par service, avec leurs missions ;
--   2. chaque poste d'agent rangé dans sa division ; les postes « Chef de bureau »
--      deviennent des postes « Chef de division » ;
--   3. un poste « Chef de division » par division, désigné comme poste de
--      responsable ; deux restent volontairement libres (Gestion des carrières,
--      Support aux utilisateurs) pour la Gestion des postes ;
--   4. un poste « Directeur » par direction, rattaché à un service de la direction
--      (sans division), désigné comme poste de responsable de la direction ;
--   5. seize agents fictifs (MEF-DIR-001 à 004, MEF-DIV-001 à 012) pour occuper
--      ces postes, avec diplôme, carrière de fonctionnaire et affectation.
-- Les noms sont inventés.

BEGIN;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM division) THEN
        RAISE EXCEPTION 'Des divisions existent déjà : script déjà passé.';
    END IF;
END $$;

-- ---------------------------------------------------------------- outils
-- Une division d'un service (par son code), avec ses missions.
CREATE FUNCTION pg_temp.division(p_code TEXT, p_service TEXT, p_nom TEXT, p_description TEXT)
RETURNS INT LANGUAGE sql AS $$
    INSERT INTO division (code, nom, description, service_id)
    VALUES (p_code, p_nom, p_description, (SELECT id FROM service WHERE code = p_service))
    RETURNING id
$$;

-- Range des postes (par leur identifiant) dans une division.
CREATE FUNCTION pg_temp.ranger(p_division TEXT, p_postes INT[]) RETURNS VOID LANGUAGE sql AS $$
    UPDATE poste SET division_id = (SELECT id FROM division WHERE code = p_division)
    WHERE id = ANY (p_postes)
$$;

-- Le poste « Chef de division » d'une division, désigné comme son responsable.
CREATE FUNCTION pg_temp.poste_chef(p_division TEXT, p_description TEXT) RETURNS INT LANGUAGE plpgsql AS $$
DECLARE v_div INT; v_service INT; v_poste INT;
BEGIN
    SELECT id, service_id INTO v_div, v_service FROM division WHERE code = p_division;
    INSERT INTO poste (intitule, description, service_id, division_id, nombre_places)
    VALUES ('Chef de division', p_description, v_service, v_div, 1)
    RETURNING id INTO v_poste;
    UPDATE division SET responsable_poste_id = v_poste WHERE id = v_div;
    RETURN v_poste;
END $$;

-- Un agent fonctionnaire fictif : diplôme principal (qui fixe sa catégorie),
-- carrière depuis l'embauche au premier grade, avancée selon les durées
-- minimales jusqu'à aujourd'hui, et affectation à ce poste depuis « affecte_le ».
CREATE FUNCTION pg_temp.agent(mat TEXT, rang INT, p_nom TEXT, p_prenom TEXT, p_sexe TEXT, naissance DATE,
                              niveau INT, obtention DATE, embauche DATE, p_poste INT, affecte_le DATE)
RETURNS INT LANGUAGE plpgsql AS $$
DECLARE
    v_id INT; v_cat INT; v_dom INT; v_etab INT;
    v_code TEXT; v_debut DATE; v_duree INT; v_ordre TEXT[]; v_pos INT;
BEGIN
    SELECT categorie_id INTO v_cat FROM niveau_diplome WHERE id = niveau;
    INSERT INTO employe (matricule, nom, prenom, sexe, adresse, cin, telephone, date_naissance,
                         lieu_naissance, date_embauche, type_emploi_id, categorie_id, lieu_travail)
    VALUES (mat, p_nom, p_prenom, p_sexe, 'Antananarivo', '1019' || LPAD((8800 + rang)::text, 8, '0'),
            '03321' || LPAD(rang::text, 5, '0'), naissance, 'Antananarivo', embauche,
            (SELECT id FROM type_emploi WHERE nom = 'Fonctionnaire'), v_cat, 'Siège administratif')
    RETURNING id INTO v_id;

    SELECT domaine_id, etablissement_id INTO v_dom, v_etab
    FROM employe_diplome WHERE niveau_id = niveau
    GROUP BY domaine_id, etablissement_id ORDER BY COUNT(*) DESC LIMIT 1;
    INSERT INTO employe_diplome (employe_id, date_obtention, numero_diplome, principal, observation,
                                 niveau_id, domaine_id, etablissement_id)
    VALUES (v_id, obtention, 'ORG-DIP-' || v_id, TRUE, 'Diplôme fictif (organisation des divisions)',
            niveau, v_dom, v_etab);

    INSERT INTO historique_carriere (employe_id, date_debut, echelon_id, categorie_id)
    VALUES (v_id, embauche, (SELECT id FROM echelon WHERE code = '3C1E'), v_cat);
    v_ordre := ARRAY['3C1E','3C2E','3C3E','2C1E','2C2E','2C3E','1C1E','1C2E','1C3E',
                     'PC1E','PC2E','PC3E','EC1E','EC2E','EC3E'];
    LOOP
        SELECT ec.code, hc.date_debut, ec.duree_min INTO v_code, v_debut, v_duree
        FROM historique_carriere hc JOIN echelon ec ON ec.id = hc.echelon_id
        WHERE hc.employe_id = v_id AND hc.date_fin IS NULL;
        v_pos := array_position(v_ordre, v_code);
        EXIT WHEN v_duree IS NULL OR v_pos >= array_length(v_ordre, 1)
               OR (v_debut + make_interval(years => v_duree))::date > CURRENT_DATE;
        UPDATE historique_carriere SET date_fin = (v_debut + make_interval(years => v_duree))::date - 1
        WHERE employe_id = v_id AND date_fin IS NULL;
        INSERT INTO historique_carriere (employe_id, date_debut, echelon_id, categorie_id)
        VALUES (v_id, (v_debut + make_interval(years => v_duree))::date,
                (SELECT id FROM echelon WHERE code = v_ordre[v_pos + 1]), v_cat);
    END LOOP;

    INSERT INTO affectation (employe_id, poste_id, service_id, date_debut, observation)
    VALUES (v_id, p_poste, (SELECT service_id FROM poste WHERE id = p_poste), affecte_le,
            'Organisation des divisions (agent fictif)');
    RETURN v_id;
END $$;

-- ---------------------------------------------------------------- 1. divisions
SELECT pg_temp.division('SAG-COUR', 'SAG', 'Division du Courrier et de l''Accueil',
    'Reçoit, enregistre et distribue le courrier du ministère ; accueille et oriente le public.');
SELECT pg_temp.division('SAG-LOG', 'SAG', 'Division de la Logistique et du Patrimoine',
    'Gère les locaux, le mobilier, les fournitures et les véhicules ; tient l''inventaire du patrimoine.');
SELECT pg_temp.division('SPERS-CARR', 'SPERS', 'Division de la Gestion des Carrières',
    'Suit les avancements, titularisations, reclassements et départs à la retraite des agents.');
SELECT pg_temp.division('SPERS-ADP', 'SPERS', 'Division de l''Administration du Personnel',
    'Tient les dossiers individuels, les congés, les attestations et les actes administratifs des agents.');
SELECT pg_temp.division('SFORM-PLAN', 'SFORM', 'Division de la Planification des Formations',
    'Recense les besoins de formation et prépare le plan annuel de formation du ministère.');
SELECT pg_temp.division('SFORM-SUIVI', 'SFORM', 'Division du Suivi des Stages et Formations',
    'Organise les sessions, accueille les stagiaires et évalue les formations suivies.');
SELECT pg_temp.division('SDEV-APP', 'SDEV', 'Division des Applications Métier',
    'Conçoit, développe et fait évoluer les applications utilisées par les services.');
SELECT pg_temp.division('SDEV-QUAL', 'SDEV', 'Division de la Qualité Logicielle',
    'Teste les applications avant leur mise en service et suit les anomalies signalées.');
SELECT pg_temp.division('SINFRA-SYS', 'SINFRA', 'Division des Systèmes et Réseaux',
    'Administre les serveurs, le réseau, les sauvegardes et la sécurité informatique.');
SELECT pg_temp.division('SINFRA-SUP', 'SINFRA', 'Division du Support aux Utilisateurs',
    'Installe et dépanne les postes de travail ; répond aux demandes d''assistance des agents.');
SELECT pg_temp.division('SBUD-PREP', 'SBUD', 'Division de la Préparation Budgétaire',
    'Prépare le projet de budget et analyse les demandes de crédits des directions.');
SELECT pg_temp.division('SBUD-EXEC', 'SBUD', 'Division de l''Exécution Budgétaire',
    'Suit la consommation des crédits et prépare les situations d''exécution du budget.');
SELECT pg_temp.division('SCOMPT-GEN', 'SCOMPT', 'Division de la Comptabilité Générale',
    'Tient les écritures comptables et prépare les états financiers du ministère.');
SELECT pg_temp.division('SCOMPT-PAI', 'SCOMPT', 'Division des Engagements et Paiements',
    'Contrôle les engagements de dépenses et prépare les ordres de paiement.');
SELECT pg_temp.division('SJUR-CONT', 'SJUR', 'Division du Contentieux',
    'Instruit les litiges et défend les intérêts du ministère devant les juridictions.');
SELECT pg_temp.division('SJUR-TEXT', 'SJUR', 'Division des Textes et Conventions',
    'Rédige et relit les projets de textes, contrats et conventions du ministère.');

-- ---------------------------------------------------------------- 2. postes d'agents rangés
-- Service de l'Administration Générale : les deux places de « Chef de bureau »
-- deviennent deux postes de chef de division (un par division, mêmes titulaires).
UPDATE poste SET nombre_places = 1 WHERE id = 1;   -- Chef de service : une seule place
UPDATE poste SET intitule = 'Chef de division', nombre_places = 1,
                 division_id = (SELECT id FROM division WHERE code = 'SAG-COUR'),
                 description = 'Dirige la division du Courrier et de l''Accueil.'
WHERE id = 2;
UPDATE division SET responsable_poste_id = 2 WHERE code = 'SAG-COUR';
WITH nouveau AS (
    INSERT INTO poste (intitule, description, service_id, division_id, nombre_places)
    SELECT 'Chef de division', 'Dirige la division de la Logistique et du Patrimoine.', 1, id, 1
    FROM division WHERE code = 'SAG-LOG'
    RETURNING id
), designe AS (
    UPDATE division SET responsable_poste_id = (SELECT id FROM nouveau) WHERE code = 'SAG-LOG'
)
UPDATE affectation SET poste_id = (SELECT id FROM nouveau)
WHERE poste_id = 2 AND date_fin IS NULL
  AND employe_id = (SELECT id FROM employe WHERE matricule = 'MEF-012-0123');

SELECT pg_temp.ranger('SAG-COUR', ARRAY[4]);          -- Secrétaire
SELECT pg_temp.ranger('SAG-LOG', ARRAY[3]);           -- Agent administratif

-- Service du Personnel : le poste libre de « Chef de bureau » devient le chef de
-- la division des carrières (toujours libre).
UPDATE poste SET intitule = 'Chef de division',
                 division_id = (SELECT id FROM division WHERE code = 'SPERS-CARR'),
                 description = 'Dirige la division de la Gestion des Carrières.'
WHERE id = 6;
UPDATE division SET responsable_poste_id = 6 WHERE code = 'SPERS-CARR';
SELECT pg_temp.ranger('SPERS-CARR', ARRAY[7, 9]);     -- Gestionnaire RH, Assistant RH
SELECT pg_temp.ranger('SPERS-ADP', ARRAY[8, 10]);     -- Gestionnaire de dossiers, Agent administratif

SELECT pg_temp.ranger('SFORM-PLAN', ARRAY[12]);       -- Chargé de formation
SELECT pg_temp.ranger('SFORM-SUIVI', ARRAY[13, 14]);  -- Gestionnaire de formation, Assistant administratif
SELECT pg_temp.ranger('SDEV-APP', ARRAY[16, 17]);     -- Développeur, Analyste développeur
SELECT pg_temp.ranger('SDEV-QUAL', ARRAY[18]);        -- Testeur logiciel
SELECT pg_temp.ranger('SINFRA-SYS', ARRAY[20, 21]);   -- Administrateurs systèmes et réseaux
SELECT pg_temp.ranger('SINFRA-SUP', ARRAY[22]);       -- Technicien informatique
SELECT pg_temp.ranger('SBUD-PREP', ARRAY[24, 25]);    -- Gestionnaire et analyste budgétaires
SELECT pg_temp.ranger('SBUD-EXEC', ARRAY[26]);        -- Assistant administratif
SELECT pg_temp.ranger('SCOMPT-GEN', ARRAY[28, 30]);   -- Comptable, Assistant comptable
SELECT pg_temp.ranger('SCOMPT-PAI', ARRAY[29]);       -- Gestionnaire comptable
SELECT pg_temp.ranger('SJUR-CONT', ARRAY[32]);        -- Juriste
SELECT pg_temp.ranger('SJUR-TEXT', ARRAY[33, 34]);    -- Chargé d'études juridiques, Assistant juridique

-- ---------------------------------------------------------------- 3. chefs de division
SELECT pg_temp.agent('MEF-DIV-001', 1, 'RAHARISON', 'Mirana', 'F', '1981-03-14', 2, '2005-11-20', '2007-02-05',
    pg_temp.poste_chef('SPERS-ADP', 'Dirige la division de l''Administration du Personnel.'), '2019-01-02');
SELECT pg_temp.agent('MEF-DIV-002', 2, 'RANDRIANASOLO', 'Haingo', 'F', '1983-07-02', 2, '2007-10-15', '2009-03-02',
    pg_temp.poste_chef('SFORM-PLAN', 'Dirige la division de la Planification des Formations.'), '2020-07-01');
SELECT pg_temp.agent('MEF-DIV-003', 3, 'RAKOTOVAO', 'Njaka', 'M', '1979-12-23', 3, '2002-09-30', '2004-06-14',
    pg_temp.poste_chef('SFORM-SUIVI', 'Dirige la division du Suivi des Stages et Formations.'), '2016-02-01');
SELECT pg_temp.agent('MEF-DIV-004', 4, 'ANDRIAMAHEFA', 'Tsilavina', 'M', '1985-05-09', 2, '2009-12-01', '2011-01-17',
    pg_temp.poste_chef('SDEV-APP', 'Dirige la division des Applications Métier.'), '2021-03-01');
SELECT pg_temp.agent('MEF-DIV-005', 5, 'RAZAFINDRABE', 'Volatiana', 'F', '1984-10-28', 2, '2008-11-03', '2010-04-12',
    pg_temp.poste_chef('SDEV-QUAL', 'Dirige la division de la Qualité Logicielle.'), '2022-01-03');
SELECT pg_temp.agent('MEF-DIV-006', 6, 'RANDRIAMBOLOLONA', 'Mahery', 'M', '1977-01-19', 2, '2001-10-10', '2003-02-03',
    pg_temp.poste_chef('SINFRA-SYS', 'Dirige la division des Systèmes et Réseaux.'), '2015-09-01');
-- La division du Support aux Utilisateurs garde un poste de chef libre.
SELECT pg_temp.poste_chef('SINFRA-SUP', 'Dirige la division du Support aux Utilisateurs.');
SELECT pg_temp.agent('MEF-DIV-007', 7, 'RASOLOFONIRINA', 'Hoby', 'F', '1980-08-06', 2, '2004-12-12', '2006-05-02',
    pg_temp.poste_chef('SBUD-PREP', 'Dirige la division de la Préparation Budgétaire.'), '2017-01-02');
SELECT pg_temp.agent('MEF-DIV-008', 8, 'RAJAONARISON', 'Fenosoa', 'M', '1982-04-17', 3, '2005-07-25', '2007-09-03',
    pg_temp.poste_chef('SBUD-EXEC', 'Dirige la division de l''Exécution Budgétaire.'), '2018-06-01');
SELECT pg_temp.agent('MEF-DIV-009', 9, 'RAVELOJAONA', 'Saholy', 'F', '1978-11-30', 2, '2002-11-18', '2004-01-12',
    pg_temp.poste_chef('SCOMPT-GEN', 'Dirige la division de la Comptabilité Générale.'), '2014-03-03');
SELECT pg_temp.agent('MEF-DIV-010', 10, 'RAKOTONIRINA', 'Andoniaina', 'M', '1986-02-11', 2, '2010-10-29', '2012-02-06',
    pg_temp.poste_chef('SCOMPT-PAI', 'Dirige la division des Engagements et Paiements.'), '2023-01-02');
SELECT pg_temp.agent('MEF-DIV-011', 11, 'RAMAROSON', 'Tahiry', 'F', '1983-09-05', 2, '2007-12-14', '2009-07-01',
    pg_temp.poste_chef('SJUR-CONT', 'Dirige la division du Contentieux.'), '2019-09-02');
SELECT pg_temp.agent('MEF-DIV-012', 12, 'ANDRIANIRINA', 'Mbola', 'M', '1980-06-21', 2, '2004-10-08', '2006-03-06',
    pg_temp.poste_chef('SJUR-TEXT', 'Dirige la division des Textes et Conventions.'), '2016-10-03');

-- ---------------------------------------------------------------- 4 et 5. directeurs
-- Le poste de directeur est rattaché au premier service de la direction (rattachement
-- administratif), sans division ; la direction le désigne comme poste de responsable.
CREATE FUNCTION pg_temp.directeur(p_direction INT, p_service TEXT, mat TEXT, rang INT, p_nom TEXT, p_prenom TEXT,
                                  p_sexe TEXT, naissance DATE, obtention DATE, embauche DATE, nomme_le DATE)
RETURNS INT LANGUAGE plpgsql AS $$
DECLARE v_poste INT;
BEGIN
    INSERT INTO poste (intitule, description, service_id, nombre_places)
    VALUES ('Directeur', 'Dirige la ' || (SELECT nom FROM direction WHERE id = p_direction) || '.',
            (SELECT id FROM service WHERE code = p_service), 1)
    RETURNING id INTO v_poste;
    UPDATE direction SET responsable_poste_id = v_poste WHERE id = p_direction;
    RETURN pg_temp.agent(mat, rang, p_nom, p_prenom, p_sexe, naissance, 2, obtention, embauche, v_poste, nomme_le);
END $$;

SELECT pg_temp.directeur(1, 'SAG', 'MEF-DIR-001', 21, 'RAKOTOMALALA', 'Hanitra', 'F',
    '1972-02-27', '1997-06-30', '1998-09-01', '2018-04-02');
SELECT pg_temp.directeur(2, 'SDEV', 'MEF-DIR-002', 22, 'ANDRIANARIVO', 'Toavina', 'M',
    '1975-09-12', '2001-07-15', '2002-01-07', '2020-02-03');
SELECT pg_temp.directeur(3, 'SBUD', 'MEF-DIR-003', 23, 'RAZAFIMAHEFA', 'Ravaka', 'F',
    '1970-12-03', '1996-11-29', '1997-03-03', '2016-07-01');
SELECT pg_temp.directeur(4, 'SJUR', 'MEF-DIR-004', 24, 'RABEARIVELO', 'Herinjaka', 'M',
    '1974-05-18', '1999-12-10', '2000-10-02', '2021-05-03');

COMMIT;
