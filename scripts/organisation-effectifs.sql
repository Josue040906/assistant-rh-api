-- Effectifs de l'organisation (données FICTIVES), à passer une fois après
-- scripts/organisation-divisions.sql :
--   1. deux services rattachés directement au ministère, sans direction : le
--      Service de la Communication et le Service de l'Audit Interne, chacun avec
--      son chef, deux divisions, leurs chefs et leurs postes ;
--   2. chaque division compte au moins cinq agents en activité, sans son chef :
--      les agents manquants sont créés (MEF-AG-001…), avec diplôme, carrière
--      (fonctionnaire, contractuel ou stagiaire) et affectation ; chaque ajout
--      ouvre une place de plus sur le poste, les places déjà libres le restent.
-- Les agents existants ne sont ni supprimés ni déplacés. Les noms sont inventés.

BEGIN;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM service WHERE code IN ('SCOM', 'SAUDIT')) THEN
        RAISE EXCEPTION 'Les services non rattachés existent déjà : script déjà passé.';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM division) THEN
        RAISE EXCEPTION 'Passer d''abord scripts/organisation-divisions.sql.';
    END IF;
END $$;

-- ---------------------------------------------------------------- outils
CREATE TEMP TABLE compteur (n INT) ON COMMIT DROP;
INSERT INTO compteur VALUES (0);
-- Les postes qui existaient avant ce script : leurs places libres doivent le rester.
CREATE TEMP TABLE postes_existants ON COMMIT DROP AS SELECT id FROM poste;

-- Un nom inventé, différent à chaque appel (prénoms et noms malgaches courants).
CREATE FUNCTION pg_temp.prenom(i INT, sexe TEXT) RETURNS TEXT LANGUAGE sql AS $$
    SELECT CASE WHEN sexe = 'F'
        THEN (ARRAY['Voahangy','Tiana','Fanja','Lalao','Nirina','Haingo','Mamisoa','Rindra','Sandra','Ony',
                    'Miora','Hanta','Volana','Fara','Hasina','Malala','Soa','Nomena','Zo','Bodo'])[1 + i % 20]
        ELSE (ARRAY['Rado','Andry','Tojo','Hery','Mamy','Faly','Lova','Toky','Fetra','Hasina',
                    'Njaka','Rija','Tahina','Ando','Fidy','Mahery','Solofo','Heritiana','Tsiry','Haja'])[1 + i % 20]
    END
$$;

CREATE FUNCTION pg_temp.nom(i INT) RETURNS TEXT LANGUAGE sql AS $$
    SELECT (ARRAY['RAKOTOARISOA','RANDRIANASOLO','RAZAFINDRAKOTO','ANDRIAMANANTENA','RASOLONJATOVO',
                  'RAHARIMALALA','RANAIVOSON','RAMAMONJISOA','ANDRIANAIVO','RAKOTONDRAINIBE',
                  'RAVELOMANANA','RAZAKAMANANA','RANDRIAMIHAJA','RATSIMBAZAFY','ANDRIANTSITOHAINA',
                  'RABEHARISOA','RAJAONSON','RAKOTOMAHEFA','RAMANANTSOA','RAFANOMEZANTSOA',
                  'RAZAFIMANJATO','RANDRIANJAKA','ANDRIAMBOLOLONA'])[1 + (i * 7) % 23]
$$;

-- Le niveau de diplôme qui convient au poste (identifiant de niveau_diplome).
CREATE FUNCTION pg_temp.niveau(intitule TEXT, i INT) RETURNS INT LANGUAGE sql AS $$
    SELECT CASE
        WHEN intitule ~* '^(agent|secr|assistant|technicien)' THEN (ARRAY[5, 4, 4])[1 + i % 3]   -- Bac, Bac +2
        ELSE (ARRAY[3, 2, 3])[1 + i % 3]                                                         -- Licence, Master
    END
$$;

-- Un agent fictif à ce poste : diplôme principal (qui fixe sa catégorie), carrière
-- au premier grade de son parcours avancée selon les durées minimales, affectation.
-- type : Fonctionnaire, Agent contractuel ou Stagiaire.
CREATE FUNCTION pg_temp.agent(p_poste INT, p_type TEXT, embauche DATE) RETURNS INT LANGUAGE plpgsql AS $$
DECLARE
    i INT; v_sexe TEXT; v_id INT; v_niveau INT; v_cat INT; v_dom INT; v_etab INT;
    v_code TEXT; v_debut DATE; v_duree INT; v_ordre TEXT[]; v_pos INT;
BEGIN
    UPDATE compteur SET n = n + 1 RETURNING n INTO i;
    v_sexe := CASE WHEN i % 2 = 0 THEN 'F' ELSE 'M' END;
    v_niveau := pg_temp.niveau((SELECT intitule FROM poste WHERE id = p_poste), i);
    SELECT categorie_id INTO v_cat FROM niveau_diplome WHERE id = v_niveau;

    INSERT INTO employe (matricule, nom, prenom, sexe, adresse, cin, telephone, date_naissance,
                         lieu_naissance, date_embauche, type_emploi_id, categorie_id, lieu_travail)
    VALUES ('MEF-AG-' || LPAD(i::text, 3, '0'), pg_temp.nom(i), pg_temp.prenom(i, v_sexe), v_sexe, 'Antananarivo',
            '1019' || LPAD((9000 + i)::text, 8, '0'), '03322' || LPAD(i::text, 5, '0'),
            (embauche - make_interval(years => 22 + i % 9, days => i % 200))::date, 'Antananarivo', embauche,
            (SELECT id FROM type_emploi WHERE nom = p_type), v_cat, 'Siège administratif')
    RETURNING id INTO v_id;

    SELECT domaine_id, etablissement_id INTO v_dom, v_etab
    FROM employe_diplome WHERE niveau_id = v_niveau
    GROUP BY domaine_id, etablissement_id ORDER BY COUNT(*) DESC, domaine_id LIMIT 1;
    INSERT INTO employe_diplome (employe_id, date_obtention, numero_diplome, principal, observation,
                                 niveau_id, domaine_id, etablissement_id)
    VALUES (v_id, (embauche - INTERVAL '10 months')::date, 'ORG-DIP-' || v_id, TRUE,
            'Diplôme fictif (effectifs de l''organisation)', v_niveau, v_dom, v_etab);

    v_ordre := CASE p_type
        WHEN 'Stagiaire' THEN ARRAY['ST01E']
        WHEN 'Agent contractuel' THEN ARRAY['A11E','A12E','A13E','A14E','A15E','A16E','A17E','A18E','A19E']
        ELSE ARRAY['3C1E','3C2E','3C3E','2C1E','2C2E','2C3E','1C1E','1C2E','1C3E',
                   'PC1E','PC2E','PC3E','EC1E','EC2E','EC3E'] END;
    INSERT INTO historique_carriere (employe_id, date_debut, echelon_id, categorie_id)
    VALUES (v_id, embauche, (SELECT id FROM echelon WHERE code = v_ordre[1]), v_cat);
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
    VALUES (v_id, p_poste, (SELECT service_id FROM poste WHERE id = p_poste), embauche,
            'Effectifs de l''organisation (agent fictif)');
    RETURN v_id;
END $$;

-- Le jour d'embauche du i-ème agent : de 2004 à 2024, un stagiaire en 2025-2026.
CREATE FUNCTION pg_temp.embauche(p_type TEXT) RETURNS DATE LANGUAGE sql AS $$
    SELECT CASE WHEN p_type = 'Stagiaire'
        THEN make_date(2025, 1 + n % 12, 1 + n % 27)
        ELSE make_date(2004 + (n * 5) % 21, 1 + (n * 7) % 12, 1 + (n * 3) % 27) END
    FROM compteur
$$;

-- Le type d'emploi du prochain agent : surtout des fonctionnaires.
CREATE FUNCTION pg_temp.type_suivant() RETURNS TEXT LANGUAGE sql AS $$
    SELECT CASE WHEN (n + 1) % 9 = 0 THEN 'Stagiaire'
                WHEN (n + 1) % 4 = 0 THEN 'Agent contractuel'
                ELSE 'Fonctionnaire' END
    FROM compteur
$$;

-- Un agent de plus sur ce poste, puis l'agent. Un poste qui existait déjà gagne une
-- place (ses places libres restent libres) ; un poste créé ici n'en gagne qu'une fois plein.
CREATE FUNCTION pg_temp.recruter(p_poste INT) RETURNS INT LANGUAGE plpgsql AS $$
DECLARE v_type TEXT := pg_temp.type_suivant();
BEGIN
    UPDATE poste p SET nombre_places = p.nombre_places + 1
    WHERE p.id = p_poste
      AND (EXISTS (SELECT 1 FROM postes_existants pe WHERE pe.id = p.id)
           OR (SELECT COUNT(*) FROM affectation a WHERE a.poste_id = p.id AND a.date_fin IS NULL) >= p.nombre_places);
    RETURN pg_temp.agent(p_poste, v_type, pg_temp.embauche(v_type));
END $$;

-- Un poste (une place), dans un service et éventuellement une division.
CREATE FUNCTION pg_temp.poste(p_intitule TEXT, p_service TEXT, p_division TEXT, p_description TEXT)
RETURNS INT LANGUAGE sql AS $$
    INSERT INTO poste (intitule, description, service_id, division_id, nombre_places)
    VALUES (p_intitule, p_description, (SELECT id FROM service WHERE code = p_service),
            (SELECT id FROM division WHERE code = p_division), 1)
    RETURNING id
$$;

-- ---------------------------------------------------------------- 1. services non rattachés
INSERT INTO service (code, nom, description, direction_id) VALUES
    ('SCOM', 'Service de la Communication',
     'Fait connaître l''action du ministère : relations avec la presse, publications, site internet et réseaux sociaux.',
     NULL),
    ('SAUDIT', 'Service de l''Audit Interne',
     'Contrôle le bon emploi des moyens du ministère et propose des améliorations aux directions et services.',
     NULL);

INSERT INTO division (code, nom, description, service_id) VALUES
    ('SCOM-PRESSE', 'Division des Relations Presse et Publications',
     'Rédige les communiqués et les publications, organise les conférences de presse et suit les médias.',
     (SELECT id FROM service WHERE code = 'SCOM')),
    ('SCOM-NUM', 'Division de la Communication Numérique',
     'Anime le site internet et les réseaux sociaux du ministère ; produit les visuels et les vidéos.',
     (SELECT id FROM service WHERE code = 'SCOM')),
    ('SAUDIT-FIN', 'Division de l''Audit Financier',
     'Vérifie les comptes, les dépenses et la régularité des opérations financières.',
     (SELECT id FROM service WHERE code = 'SAUDIT')),
    ('SAUDIT-ORG', 'Division de l''Audit Organisationnel',
     'Évalue l''organisation et les procédures des services, et suit la mise en œuvre des recommandations.',
     (SELECT id FROM service WHERE code = 'SAUDIT'));

-- Chef de service (hors division) et chefs de division, désignés et pourvus.
DO $$
DECLARE v_poste INT; ligne RECORD;
BEGIN
    FOR ligne IN SELECT * FROM (VALUES
            ('SCOM', NULL::text, 'Chef de service', 'Dirige le Service de la Communication.'),
            ('SAUDIT', NULL, 'Chef de service', 'Dirige le Service de l''Audit Interne.'),
            ('SCOM', 'SCOM-PRESSE', 'Chef de division', 'Dirige la division des Relations Presse et Publications.'),
            ('SCOM', 'SCOM-NUM', 'Chef de division', 'Dirige la division de la Communication Numérique.'),
            ('SAUDIT', 'SAUDIT-FIN', 'Chef de division', 'Dirige la division de l''Audit Financier.'),
            ('SAUDIT', 'SAUDIT-ORG', 'Chef de division', 'Dirige la division de l''Audit Organisationnel.'))
            AS t(service, division, intitule, description) LOOP
        v_poste := pg_temp.poste(ligne.intitule, ligne.service, ligne.division, ligne.description);
        IF ligne.division IS NULL THEN
            UPDATE service SET responsable_poste_id = v_poste WHERE code = ligne.service;
        ELSE
            UPDATE division SET responsable_poste_id = v_poste WHERE code = ligne.division;
        END IF;
        UPDATE poste SET nombre_places = 1 WHERE id = v_poste;
        PERFORM pg_temp.agent(v_poste, 'Fonctionnaire', make_date(2005 + (SELECT n FROM compteur) % 6, 3, 1));
    END LOOP;
END $$;

-- Les postes d'agents des nouvelles divisions (pourvus à l'étape 2).
SELECT pg_temp.poste('Chargé de communication', 'SCOM', 'SCOM-PRESSE',
    'Rédige les communiqués et les articles, prépare les dossiers de presse.');
SELECT pg_temp.poste('Rédacteur', 'SCOM', 'SCOM-PRESSE',
    'Écrit et relit les publications du ministère.');
SELECT pg_temp.poste('Gestionnaire de contenus numériques', 'SCOM', 'SCOM-NUM',
    'Publie et met à jour les contenus du site internet et des réseaux sociaux.');
SELECT pg_temp.poste('Infographiste', 'SCOM', 'SCOM-NUM',
    'Conçoit les visuels, affiches et supports graphiques.');
SELECT pg_temp.poste('Auditeur financier', 'SAUDIT', 'SAUDIT-FIN',
    'Contrôle les comptes et les opérations de dépense.');
SELECT pg_temp.poste('Assistant d''audit', 'SAUDIT', 'SAUDIT-FIN',
    'Prépare les pièces et les tableaux des missions d''audit.');
SELECT pg_temp.poste('Auditeur interne', 'SAUDIT', 'SAUDIT-ORG',
    'Mène les missions d''audit des services et rédige les rapports.');
SELECT pg_temp.poste('Contrôleur de gestion', 'SAUDIT', 'SAUDIT-ORG',
    'Suit les indicateurs d''activité et de coût des services.');

-- ---------------------------------------------------------------- 2. cinq agents par division
-- Pour chaque division, tant qu'elle compte moins de cinq agents en activité (hors
-- son chef), un agent rejoint celui de ses postes d'agent qui en a le moins.
DO $$
DECLARE dv RECORD; v_nombre INT; v_poste INT;
BEGIN
    FOR dv IN SELECT id, responsable_poste_id FROM division ORDER BY id LOOP
        LOOP
            SELECT COUNT(*) INTO v_nombre
            FROM affectation a JOIN poste p ON p.id = a.poste_id JOIN employe e ON e.id = a.employe_id
            WHERE p.division_id = dv.id AND a.date_fin IS NULL AND e.date_retraite IS NULL
              AND p.id IS DISTINCT FROM dv.responsable_poste_id;
            EXIT WHEN v_nombre >= 5;
            SELECT p.id INTO v_poste
            FROM poste p
            WHERE p.division_id = dv.id AND p.id IS DISTINCT FROM dv.responsable_poste_id
            ORDER BY (SELECT COUNT(*) FROM affectation a WHERE a.poste_id = p.id AND a.date_fin IS NULL), p.id
            LIMIT 1;
            IF v_poste IS NULL THEN
                RAISE EXCEPTION 'La division % n''a aucun poste d''agent.', dv.id;
            END IF;
            PERFORM pg_temp.recruter(v_poste);
        END LOOP;
    END LOOP;
END $$;

COMMIT;
