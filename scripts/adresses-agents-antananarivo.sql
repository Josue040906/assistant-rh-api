-- Adresses des agents de test : un quartier (fokontany) d'Antananarivo ou des
-- environs, choisi dans le référentiel des localités. L'adresse écrite suit le
-- même format que le formulaire : « Région / District / Commune / Quartier ».
-- Rejouable ; appelé aussi par reinitialisation-agents-test.sql.
-- À lancer après la migration V20261222_04 (adresses limitées à Antananarivo).
WITH choix(matricule, quartier, district) AS (
    VALUES
        ('SPERS-001', 'Faravohitra Ambony',          '1er Arrondissement'),
        ('SPERS-002', 'Ankorondrano Andrefana',      '3e Arrondissement'),
        ('SPERS-003', 'Ampandrana Atsinanana',       '3e Arrondissement'),
        ('SPERS-004', 'Behoririka',                  '3e Arrondissement'),
        ('SPERS-005', 'Mahamasina Atsimo',           '4e Arrondissement'),
        ('SPERS-006', 'Faliarivo Ambanidia',         '2e Arrondissement'),
        ('SPERS-007', 'Itaosy',                      'Antananarivo Atsimondrano'),
        ('SPERS-008', 'Andravoahangy Tsena',         '3e Arrondissement'),
        ('DM001',     'Fandrakotra',                 'Antananarivo Avaradrano'),
        ('TEST-001',  'Antanimalalaka Analakely',    '1er Arrondissement'),
        ('TEST-002',  'Anatihazo Isotry',            '1er Arrondissement'),
        ('TEST-003',  'Ambohimangakely',             'Antananarivo Avaradrano'),
        ('IM-1234',   'Talatamaty',                  'Ambohidratrimo')
),
lieu AS (
    SELECT c.matricule, f.id AS localite_id,
           r.nom || ' / ' || d.nom || ' / ' || co.nom || ' / ' || f.nom AS adresse
    FROM choix c
    JOIN localite d ON d.niveau = 'DISTRICT' AND d.nom = c.district
    JOIN localite r ON r.id = d.parent_id
    JOIN localite co ON co.parent_id = d.id AND co.niveau = 'COMMUNE'
    JOIN localite f ON f.parent_id = co.id AND f.niveau = 'FOKONTANY' AND f.nom = c.quartier
)
UPDATE employe e
SET localite_residence_id = lieu.localite_id,
    adresse = lieu.adresse
FROM lieu
WHERE e.matricule = lieu.matricule;
