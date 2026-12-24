-- La rétrogradation : l'agent descend à un échelon plus bas de son parcours, dans sa
-- catégorie. Décidée et signée, elle s'applique aujourd'hui ou se programme.
ALTER TABLE decision_programmee DROP CONSTRAINT decision_programmee_type_code_check;
ALTER TABLE decision_programmee ADD CONSTRAINT decision_programmee_type_code_check CHECK (type_code IN (
    'AVANCEMENT', 'TITULARISATION', 'RECLASSEMENT', 'MUTATION', 'RETRAITE', 'DEPART', 'RETROGRADATION'
));
