-- Carrières manquantes : quelques agents créés avant la refonte des carrières
-- (octobre 2026) n'ont aucune période de carrière, donc ni analyse ni simulation.
-- Chaque agent en activité sans période en reçoit une : premier grade de son
-- parcours le jour de son embauche, puis les grades suivants selon les durées
-- minimales jusqu'à aujourd'hui. Sans catégorie, la catégorie vient de son
-- diplôme le plus élevé (sinon la catégorie III). Rejouable : ne touche que les
-- agents sans aucune période.

BEGIN;

UPDATE employe e
SET categorie_id = COALESCE(
        (SELECT n.categorie_id FROM employe_diplome d JOIN niveau_diplome n ON n.id = d.niveau_id
         WHERE d.employe_id = e.id ORDER BY n.categorie_id DESC LIMIT 1),
        (SELECT id FROM categorie WHERE code = 'III'))
WHERE e.categorie_id IS NULL AND e.date_retraite IS NULL
  AND NOT EXISTS (SELECT 1 FROM historique_carriere h WHERE h.employe_id = e.id);

DO $$
DECLARE
    ag RECORD; v_ordre TEXT[]; v_code TEXT; v_debut DATE; v_duree INT; v_pos INT;
BEGIN
    FOR ag IN
        SELECT e.id, e.date_embauche, e.categorie_id, te.nom AS type_emploi
        FROM employe e JOIN type_emploi te ON te.id = e.type_emploi_id
        WHERE e.date_retraite IS NULL AND e.date_embauche IS NOT NULL
          AND NOT EXISTS (SELECT 1 FROM historique_carriere h WHERE h.employe_id = e.id)
    LOOP
        v_ordre := CASE ag.type_emploi
            WHEN 'Stagiaire' THEN ARRAY['ST01E']
            WHEN 'Agent contractuel' THEN ARRAY['A11E','A12E','A13E','A14E','A15E','A16E','A17E','A18E','A19E']
            ELSE ARRAY['3C1E','3C2E','3C3E','2C1E','2C2E','2C3E','1C1E','1C2E','1C3E',
                       'PC1E','PC2E','PC3E','EC1E','EC2E','EC3E'] END;
        INSERT INTO historique_carriere (employe_id, date_debut, echelon_id, categorie_id)
        VALUES (ag.id, ag.date_embauche, (SELECT id FROM echelon WHERE code = v_ordre[1]), ag.categorie_id);
        LOOP
            SELECT ec.code, hc.date_debut, ec.duree_min INTO v_code, v_debut, v_duree
            FROM historique_carriere hc JOIN echelon ec ON ec.id = hc.echelon_id
            WHERE hc.employe_id = ag.id AND hc.date_fin IS NULL;
            v_pos := array_position(v_ordre, v_code);
            EXIT WHEN v_duree IS NULL OR v_pos >= array_length(v_ordre, 1)
                   OR (v_debut + make_interval(years => v_duree))::date > CURRENT_DATE;
            UPDATE historique_carriere SET date_fin = (v_debut + make_interval(years => v_duree))::date - 1
            WHERE employe_id = ag.id AND date_fin IS NULL;
            INSERT INTO historique_carriere (employe_id, date_debut, echelon_id, categorie_id)
            VALUES (ag.id, (v_debut + make_interval(years => v_duree))::date,
                    (SELECT id FROM echelon WHERE code = v_ordre[v_pos + 1]), ag.categorie_id);
        END LOOP;
    END LOOP;
END $$;

COMMIT;
