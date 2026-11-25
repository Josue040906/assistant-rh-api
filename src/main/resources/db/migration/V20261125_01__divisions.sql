-- Divisions et chefs désignés.
--
-- Une direction contient des services, un service contient des divisions, et
-- c'est dans les divisions que travaillent les agents : un poste appartient à
-- son service et, s'il n'est pas un poste de chef de service ou de directeur,
-- à une division de ce service.
--
-- Le chef d'une direction, d'un service ou d'une division n'est plus deviné
-- d'après l'intitulé du poste (« Chef de… », « Directeur… ») : chaque structure
-- désigne son poste de responsable, et le chef est l'agent qui occupe ce poste.

CREATE TABLE division (
    id INTEGER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code VARCHAR(20) NOT NULL UNIQUE,
    nom VARCHAR(200) NOT NULL,
    description TEXT,
    service_id INTEGER NOT NULL REFERENCES service(id),
    -- Pour que la division d'un poste soit forcément une division de son service.
    CONSTRAINT uq_division_service UNIQUE (id, service_id)
);
CREATE INDEX idx_division_service ON division (service_id);

ALTER TABLE poste ADD COLUMN division_id INTEGER;
ALTER TABLE poste ADD CONSTRAINT fk_poste_division
    FOREIGN KEY (division_id, service_id) REFERENCES division (id, service_id);
CREATE INDEX idx_poste_division ON poste (division_id);

-- Le poste du responsable de chaque structure (au plus un, et un poste ne dirige
-- qu'une structure de chaque niveau).
ALTER TABLE direction ADD COLUMN responsable_poste_id INTEGER UNIQUE
    REFERENCES poste(id) ON DELETE SET NULL;
ALTER TABLE service ADD COLUMN responsable_poste_id INTEGER UNIQUE
    REFERENCES poste(id) ON DELETE SET NULL;
ALTER TABLE division ADD COLUMN responsable_poste_id INTEGER UNIQUE
    REFERENCES poste(id) ON DELETE SET NULL;

-- Reprise de l'existant : le poste « Chef de service » d'un service en devient le
-- poste de responsable, le poste « Directeur » rattaché à une direction aussi.
UPDATE service s
SET responsable_poste_id = (
    SELECT p.id FROM poste p
    WHERE p.service_id = s.id AND p.intitule ILIKE 'chef de service%'
    ORDER BY p.id LIMIT 1
);

UPDATE direction d
SET responsable_poste_id = (
    SELECT p.id FROM poste p JOIN service s ON s.id = p.service_id
    WHERE s.direction_id = d.id
      AND (p.intitule ILIKE 'directeur%' OR p.intitule ILIKE 'directrice%')
    ORDER BY p.id LIMIT 1
);

-- Qui dirige quoi : le poste de responsable de chaque structure, son niveau
-- (DIRECTION, SERVICE, DIVISION) et la structure dirigée. Seule source de vérité
-- pour reconnaître un chef dans les requêtes.
CREATE VIEW responsabilite AS
SELECT d.responsable_poste_id AS poste_id, 'DIRECTION'::varchar(10) AS niveau, 1 AS rang,
       d.id AS structure_id, d.nom AS structure, d.id AS direction_id,
       NULL::integer AS service_id, NULL::integer AS division_id
FROM direction d WHERE d.responsable_poste_id IS NOT NULL
UNION ALL
SELECT s.responsable_poste_id, 'SERVICE', 2, s.id, s.nom, s.direction_id, s.id, NULL
FROM service s WHERE s.responsable_poste_id IS NOT NULL
UNION ALL
SELECT dv.responsable_poste_id, 'DIVISION', 3, dv.id, dv.nom, s.direction_id, s.id, dv.id
FROM division dv JOIN service s ON s.id = dv.service_id WHERE dv.responsable_poste_id IS NOT NULL;
