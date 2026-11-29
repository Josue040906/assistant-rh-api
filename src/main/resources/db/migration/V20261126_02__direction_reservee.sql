-- Diriger une structure (direction, service, division) est réservé aux types
-- d'emploi qui le permettent : un stagiaire ou un agent contractuel n'occupe pas
-- le poste d'un chef. La règle est une donnée (type_emploi.peut_diriger), pas du code.
--
-- L'API vérifie la règle avant d'écrire (message clair à l'utilisateur) ; les
-- déclencheurs ci-dessous la garantissent quelle que soit la voie d'écriture.

ALTER TABLE type_emploi ADD COLUMN peut_diriger BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE type_emploi SET peut_diriger = TRUE WHERE nom = 'Fonctionnaire';

-- La raison pour laquelle cet agent ne peut pas occuper ce poste (NULL : il le peut).
CREATE FUNCTION empechement_direction(p_type_emploi_id INTEGER, p_poste_id INTEGER)
RETURNS TEXT LANGUAGE sql STABLE AS $$
    SELECT format('Le poste de responsable de « %s » est réservé aux agents qui peuvent diriger (%s) : un agent %s ne peut pas l''occuper.',
                  r.structure,
                  (SELECT string_agg(t.nom, ', ' ORDER BY t.nom) FROM type_emploi t WHERE t.peut_diriger),
                  lower(te.nom))
    FROM responsabilite r
    JOIN type_emploi te ON te.id = p_type_emploi_id
    WHERE r.poste_id = p_poste_id AND NOT te.peut_diriger
    LIMIT 1
$$;

-- Une affectation en cours sur un poste de responsable.
CREATE FUNCTION verifier_affectation_direction() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE raison TEXT;
BEGIN
    IF NEW.date_fin IS NULL THEN
        SELECT empechement_direction(e.type_emploi_id, NEW.poste_id) INTO raison
        FROM employe e WHERE e.id = NEW.employe_id;
        IF raison IS NOT NULL THEN
            RAISE EXCEPTION '%', raison USING ERRCODE = 'check_violation';
        END IF;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER affectation_direction_reservee
BEFORE INSERT OR UPDATE OF poste_id, employe_id, date_fin ON affectation
FOR EACH ROW EXECUTE FUNCTION verifier_affectation_direction();

-- Un agent qui change de type d'emploi alors qu'il occupe un poste de responsable.
CREATE FUNCTION verifier_type_emploi_direction() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE raison TEXT;
BEGIN
    SELECT empechement_direction(NEW.type_emploi_id, a.poste_id) INTO raison
    FROM affectation a
    WHERE a.employe_id = NEW.id AND a.date_fin IS NULL
      AND empechement_direction(NEW.type_emploi_id, a.poste_id) IS NOT NULL
    LIMIT 1;
    IF raison IS NOT NULL THEN
        RAISE EXCEPTION '%', raison USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER employe_direction_reservee
BEFORE UPDATE OF type_emploi_id ON employe
FOR EACH ROW EXECUTE FUNCTION verifier_type_emploi_direction();

-- Désigner comme poste de responsable un poste occupé par un agent qui ne peut pas diriger.
CREATE FUNCTION verifier_designation_direction() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE occupant TEXT;
BEGIN
    IF NEW.responsable_poste_id IS NOT NULL THEN
        SELECT concat_ws(' ', e.prenom, e.nom) || ' (' || lower(te.nom) || ')' INTO occupant
        FROM affectation a
        JOIN employe e ON e.id = a.employe_id
        JOIN type_emploi te ON te.id = e.type_emploi_id
        WHERE a.poste_id = NEW.responsable_poste_id AND a.date_fin IS NULL AND NOT te.peut_diriger
        LIMIT 1;
        IF occupant IS NOT NULL THEN
            RAISE EXCEPTION 'Ce poste est occupé par % : un agent de ce type ne peut pas diriger. Affectez-le d''abord ailleurs.', occupant
                USING ERRCODE = 'check_violation';
        END IF;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER direction_designation_reservee
BEFORE INSERT OR UPDATE OF responsable_poste_id ON direction
FOR EACH ROW EXECUTE FUNCTION verifier_designation_direction();
CREATE TRIGGER service_designation_reservee
BEFORE INSERT OR UPDATE OF responsable_poste_id ON service
FOR EACH ROW EXECUTE FUNCTION verifier_designation_direction();
CREATE TRIGGER division_designation_reservee
BEFORE INSERT OR UPDATE OF responsable_poste_id ON division
FOR EACH ROW EXECUTE FUNCTION verifier_designation_direction();
