-- La demande de reclassement : l'agent demande à être classé dans la catégorie
-- de son diplôme le plus élevé. Comme les autres demandes de carrière, elle
-- s'adresse par défaut au décideur de la demande de titularisation.
INSERT INTO type_document (code, libelle, description, destinataire_poste_id)
SELECT 'RECLASSEMENT', 'Demande de reclassement',
       'Classement dans la catégorie correspondant au diplôme le plus élevé de l''agent.',
       (SELECT destinataire_poste_id FROM type_document WHERE code = 'TITULARISATION')
ON CONFLICT (code) DO NOTHING;
