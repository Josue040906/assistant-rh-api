-- Départs d'agents FICTIFS, pour l'historique des sorties (2005 à 2026), à passer
-- une fois après la migration V20261126_01__depart_agent.sql. Chaque agent
-- (MEF-DEP-001 à 032) a été embauché, a fait carrière, a occupé un poste, puis
-- est parti : retraite, démission, fin de contrat, détachement, disponibilité,
-- décès ou licenciement. Son affectation et sa carrière se ferment la veille de
-- son départ ; les effectifs actuels ne changent pas. Les noms sont inventés.

BEGIN;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM employe WHERE matricule LIKE 'MEF-DEP-%') THEN
        RAISE EXCEPTION 'Les départs fictifs existent déjà : script déjà passé.';
    END IF;
END $$;

DO $$
DECLARE
    k INT; v_motif TEXT; v_type TEXT; v_depart DATE; v_embauche DATE; v_sexe TEXT; v_niveau INT; v_cat INT;
    v_id INT; v_dom INT; v_etab INT; v_poste INT; v_ordre TEXT[]; v_code TEXT; v_debut DATE; v_duree INT; v_pos INT;
    motifs TEXT[] := ARRAY['DEMISSION','RETRAITE','FIN_CONTRAT','DETACHEMENT','RETRAITE','DISPONIBILITE',
                           'DEMISSION','DECES','FIN_CONTRAT','LICENCIEMENT','RETRAITE','DEMISSION'];
    prenoms TEXT[] := ARRAY['Lanto','Vola','Rivo','Felana','Hajaina','Nantenaina','Liva','Ravo','Mihaja','Dera',
                            'Fenitra','Sitraka','Onja','Tsiky','Kanto','Narindra'];
    noms TEXT[] := ARRAY['RAKOTOVELO','RANDRIAMANALINA','RAZAFINDRAIBE','ANDRIAMIHARIMANANA','RABEMAHAFALY',
                         'RATOVONIRINA','RAHERIMANANA','RAKOTONOMENJANAHARY','ANDRIANALY','RAFALIMANANA',
                         'RASAMOELINA','RAMAROJAONA','RAZANAKOTO'];
BEGIN
    FOR k IN 1..32 LOOP
        v_motif := motifs[1 + (k - 1) % array_length(motifs, 1)];
        v_type := CASE v_motif WHEN 'FIN_CONTRAT' THEN 'Agent contractuel' ELSE 'Fonctionnaire' END;
        v_depart := make_date(2005 + (k * 7) % 22, 1 + (k * 5) % 12, 1 + (k * 3) % 27);
        IF v_depart > CURRENT_DATE THEN
            v_depart := CURRENT_DATE - (k * 11);
        END IF;
        -- Une retraite vient après une longue carrière, les autres départs plus tôt.
        v_embauche := CASE WHEN v_motif = 'RETRAITE'
            THEN v_depart - make_interval(years => 26 + k % 5)
            ELSE v_depart - make_interval(years => 2 + k % 14, months => k % 11) END;
        v_sexe := CASE WHEN k % 2 = 0 THEN 'F' ELSE 'M' END;
        v_niveau := (ARRAY[2, 3, 3, 4, 5])[1 + k % 5];
        SELECT categorie_id INTO v_cat FROM niveau_diplome WHERE id = v_niveau;

        INSERT INTO employe (matricule, nom, prenom, sexe, adresse, cin, telephone, date_naissance, lieu_naissance,
                             date_embauche, type_emploi_id, categorie_id, lieu_travail, date_retraite)
        VALUES ('MEF-DEP-' || LPAD(k::text, 3, '0'), noms[1 + (k * 5) % array_length(noms, 1)],
                prenoms[1 + k % array_length(prenoms, 1)], v_sexe, 'Antananarivo',
                '1019' || LPAD((9500 + k)::text, 8, '0'), '03323' || LPAD(k::text, 5, '0'),
                (v_embauche - make_interval(years => 23 + k % 7))::date, 'Antananarivo', v_embauche,
                (SELECT id FROM type_emploi WHERE nom = v_type), v_cat, 'Siège administratif',
                CASE WHEN v_motif = 'RETRAITE' THEN v_depart END)
        RETURNING id INTO v_id;

        SELECT domaine_id, etablissement_id INTO v_dom, v_etab
        FROM employe_diplome WHERE niveau_id = v_niveau
        GROUP BY domaine_id, etablissement_id ORDER BY COUNT(*) DESC, domaine_id LIMIT 1;
        INSERT INTO employe_diplome (employe_id, date_obtention, numero_diplome, principal, observation,
                                     niveau_id, domaine_id, etablissement_id)
        VALUES (v_id, (v_embauche - INTERVAL '10 months')::date, 'DEP-DIP-' || v_id, TRUE,
                'Diplôme fictif (départs d''essai)', v_niveau, v_dom, v_etab);

        -- Carrière : premier grade à l'embauche, avancée selon les durées minimales jusqu'au départ.
        v_ordre := CASE v_type
            WHEN 'Agent contractuel' THEN ARRAY['A11E','A12E','A13E','A14E','A15E','A16E','A17E','A18E','A19E']
            ELSE ARRAY['3C1E','3C2E','3C3E','2C1E','2C2E','2C3E','1C1E','1C2E','1C3E',
                       'PC1E','PC2E','PC3E','EC1E','EC2E','EC3E'] END;
        INSERT INTO historique_carriere (employe_id, date_debut, echelon_id, categorie_id)
        VALUES (v_id, v_embauche, (SELECT id FROM echelon WHERE code = v_ordre[1]), v_cat);
        LOOP
            SELECT ec.code, hc.date_debut, ec.duree_min INTO v_code, v_debut, v_duree
            FROM historique_carriere hc JOIN echelon ec ON ec.id = hc.echelon_id
            WHERE hc.employe_id = v_id AND hc.date_fin IS NULL;
            v_pos := array_position(v_ordre, v_code);
            EXIT WHEN v_duree IS NULL OR v_pos >= array_length(v_ordre, 1)
                   OR (v_debut + make_interval(years => v_duree))::date >= v_depart;
            UPDATE historique_carriere SET date_fin = (v_debut + make_interval(years => v_duree))::date - 1
            WHERE employe_id = v_id AND date_fin IS NULL;
            INSERT INTO historique_carriere (employe_id, date_debut, echelon_id, categorie_id)
            VALUES (v_id, (v_debut + make_interval(years => v_duree))::date,
                    (SELECT id FROM echelon WHERE code = v_ordre[v_pos + 1]), v_cat);
        END LOOP;
        UPDATE historique_carriere SET date_fin = v_depart - 1 WHERE employe_id = v_id AND date_fin IS NULL;

        -- Un poste d'agent d'une division, occupé de l'embauche au départ.
        SELECT p.id INTO v_poste FROM poste p
        WHERE p.division_id IS NOT NULL
          AND NOT EXISTS (SELECT 1 FROM responsabilite r WHERE r.poste_id = p.id)
        ORDER BY p.id
        OFFSET (k * 3) % (SELECT COUNT(*) FROM poste p2 WHERE p2.division_id IS NOT NULL
                          AND NOT EXISTS (SELECT 1 FROM responsabilite r2 WHERE r2.poste_id = p2.id))
        LIMIT 1;
        INSERT INTO affectation (employe_id, poste_id, service_id, date_debut, date_fin, observation)
        VALUES (v_id, v_poste, (SELECT service_id FROM poste WHERE id = v_poste), v_embauche, v_depart - 1,
                'Départs d''essai (agent fictif)');

        INSERT INTO depart_agent (employe_id, date_depart, motif, reference_acte, observation)
        VALUES (v_id, v_depart, v_motif, 'Décision signée par la direction (donnée fictive)', 'Départ d''essai');
    END LOOP;
END $$;

COMMIT;
