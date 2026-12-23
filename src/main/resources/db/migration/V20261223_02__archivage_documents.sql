-- L'archivage range un document sans effacer ce qu'il est devenu.
--
-- Jusqu'ici, archiver remplaçait le statut final (APPLIQUE, REFUSE ou ANNULE)
-- par ARCHIVE : on ne savait plus, sur le document, s'il avait été appliqué ou
-- annulé, et il ne pouvait pas ressortir des archives. L'archivage devient une
-- information à part, son jour et son auteur ; le statut garde l'issue de la
-- demande. Un document archivé est un document dont archive_le est renseigné.

ALTER TABLE document
    ADD COLUMN archive_le TIMESTAMPTZ,
    ADD COLUMN archive_par INTEGER REFERENCES utilisateur(id) ON DELETE SET NULL;

-- Les documents déjà archivés retrouvent leur issue : une annulation est notée
-- dans leurs données ; sinon un refus ou un accord est enregistré (une demande
-- acceptée n'était archivable qu'appliquée) ; sans réponse, elle avait été annulée.
-- Leur jour d'archivage est celui du journal d'activité (retrouvé par son libellé,
-- le journal ne gardant que la catégorie de l'action), à défaut aujourd'hui.
UPDATE document d
SET statut = CASE
        WHEN d.donnees ? 'annulation' THEN 'ANNULE'
        WHEN d.decision_acceptee IS FALSE THEN 'REFUSE'
        WHEN d.decision_acceptee IS TRUE THEN 'APPLIQUE'
        ELSE 'ANNULE'
    END,
    archive_le = COALESCE((
        SELECT max(a.date_heure)
        FROM activite a
        WHERE a.employe_id IS NOT DISTINCT FROM d.employe_id
          AND a.description = 'Archivage du document ' || COALESCE(d.reference_document, d.id::text)
    ), now()),
    archive_par = (
        SELECT a.acteur_id
        FROM activite a
        WHERE a.employe_id IS NOT DISTINCT FROM d.employe_id
          AND a.description = 'Archivage du document ' || COALESCE(d.reference_document, d.id::text)
        ORDER BY a.date_heure DESC, a.id DESC
        LIMIT 1
    )
WHERE d.statut = 'ARCHIVE';

-- ARCHIVE n'est plus un statut ; seule une demande terminée peut être archivée.
ALTER TABLE document DROP CONSTRAINT ck_document_statut;
ALTER TABLE document
    ADD CONSTRAINT ck_document_statut
    CHECK (statut IN ('CREE', 'ACCEPTE', 'REFUSE', 'APPLIQUE', 'ANNULE'));
ALTER TABLE document
    ADD CONSTRAINT ck_document_archive_terminee
    CHECK (archive_le IS NULL OR statut IN ('APPLIQUE', 'REFUSE', 'ANNULE'));
