package com.assistantrh.assistant_rh_api.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Les pièces justificatives : la liste réglable de chaque opération
 * (piece_requise), les opérations d'un agent (operation_rh) et les pièces
 * reçues pour chacune (operation_piece).
 */
@Repository
public class PieceJustificativeRepository {

    private final JdbcTemplate jdbcTemplate;

    public PieceJustificativeRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Les pièces d'une opération (toutes, ou les actives seulement), dans leur ordre. */
    public List<Map<String, Object>> piecesRequises(String operationCode, boolean activesSeulement) {
        return jdbcTemplate.queryForList("""
                SELECT id, operation_code, libelle, obligatoire, ordre, active
                FROM piece_requise
                WHERE (CAST(? AS VARCHAR) IS NULL OR operation_code = ?) AND (NOT ? OR active)
                ORDER BY operation_code, active DESC, ordre, id
                """, operationCode, operationCode, activesSeulement);
    }

    public Optional<Map<String, Object>> pieceRequise(Integer id) {
        return jdbcTemplate.queryForList(
                "SELECT id, operation_code, libelle, obligatoire, ordre, active FROM piece_requise WHERE id = ?", id)
                .stream().findFirst();
    }

    public void modifierPieceRequise(Integer id, String libelle, boolean obligatoire, int ordre, boolean active) {
        jdbcTemplate.update(
                "UPDATE piece_requise SET libelle = ?, obligatoire = ?, ordre = ?, active = ? WHERE id = ?",
                libelle, obligatoire, ordre, active, id);
    }

    public void ajouterPieceRequise(String operationCode, String libelle, boolean obligatoire, int ordre) {
        jdbcTemplate.update("""
                INSERT INTO piece_requise (operation_code, libelle, obligatoire, ordre, active)
                VALUES (?, ?, ?, ?, TRUE)
                """, operationCode, libelle, obligatoire, ordre);
    }

    public boolean employeExiste(Integer employeId) {
        Integer nombre = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM employe WHERE id = ?", Integer.class, employeId);
        return nombre != null && nombre > 0;
    }

    /** L'agent d'une demande, si elle existe. */
    public Optional<Integer> employeDuDocument(Integer documentId) {
        return jdbcTemplate.queryForList("SELECT employe_id FROM document WHERE id = ?", Integer.class, documentId)
                .stream().findFirst();
    }

    /** L'agent d'une décision programmée, si elle existe. */
    public Optional<Integer> employeDeLaDecision(Long decisionId) {
        return jdbcTemplate.queryForList(
                "SELECT employe_id FROM decision_programmee WHERE id = ?", Integer.class, decisionId)
                .stream().findFirst();
    }

    public Optional<Map<String, Object>> operation(Integer employeId, String operationCode, LocalDate dateEffet) {
        return jdbcTemplate.queryForList("""
                SELECT id, employe_id, operation_code, date_effet, document_id, decision_id
                FROM operation_rh
                WHERE employe_id = ? AND operation_code = ? AND date_effet = ?
                """, employeId, operationCode, dateEffet).stream().findFirst();
    }

    /**
     * L'opération (créée au besoin) : la demande ou la décision d'origine
     * complète l'opération quand elle n'était pas encore notée.
     */
    public Integer assurerOperation(Integer employeId, String operationCode, LocalDate dateEffet,
                                    Integer documentId, Long decisionId, Integer acteurId) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO operation_rh (employe_id, operation_code, date_effet, document_id, decision_id, cree_par)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (employe_id, operation_code, date_effet) DO UPDATE SET
                    document_id = COALESCE(operation_rh.document_id, EXCLUDED.document_id),
                    decision_id = COALESCE(operation_rh.decision_id, EXCLUDED.decision_id)
                RETURNING id
                """, Integer.class, employeId, operationCode, dateEffet, documentId, decisionId, acteurId);
    }

    /** Les pièces reçues pour une opération, avec le fichier et qui les a indiquées. */
    public List<Map<String, Object>> piecesRecues(Integer operationId) {
        return jdbcTemplate.queryForList("""
                SELECT op.id, op.piece_requise_id, op.papier, op.indique_le,
                       op.piece_scannee_id, ps.nom_fichier,
                       NULLIF(TRIM(CONCAT_WS(' ', e.prenom, e.nom)), '') AS indique_par
                FROM operation_piece op
                LEFT JOIN piece_scannee ps ON ps.id = op.piece_scannee_id
                LEFT JOIN employe e ON e.user_id = op.indique_par
                WHERE op.operation_id = ?
                ORDER BY op.id
                """, operationId);
    }

    /** Pièce reçue : un fichier, ou « au dossier papier ». Remplace l'indication précédente de cette pièce. */
    public void indiquerPiece(Integer operationId, Integer pieceRequiseId, Integer pieceScanneeId,
                              boolean papier, Integer acteurId) {
        jdbcTemplate.update("""
                INSERT INTO operation_piece (operation_id, piece_requise_id, piece_scannee_id, papier, indique_par)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (operation_id, piece_requise_id) DO UPDATE SET
                    piece_scannee_id = EXCLUDED.piece_scannee_id,
                    papier = EXCLUDED.papier,
                    indique_par = EXCLUDED.indique_par,
                    indique_le = now()
                """, operationId, pieceRequiseId, pieceScanneeId, papier, acteurId);
    }

    public Optional<Map<String, Object>> pieceRecue(Integer operationPieceId) {
        return jdbcTemplate.queryForList("""
                SELECT op.id, op.operation_id, op.piece_requise_id, o.employe_id
                FROM operation_piece op JOIN operation_rh o ON o.id = op.operation_id
                WHERE op.id = ?
                """, operationPieceId).stream().findFirst();
    }

    public void retirerPiece(Integer operationPieceId) {
        jdbcTemplate.update("DELETE FROM operation_piece WHERE id = ?", operationPieceId);
    }

    /**
     * Les opérations auxquelles il manque au moins une pièce obligatoire (active),
     * de la plus récente à la plus ancienne, avec les pièces qui manquent.
     */
    public List<Map<String, Object>> operationsIncompletes(Integer employeId, int limite) {
        return jdbcTemplate.queryForList("""
                SELECT o.id, o.employe_id, o.operation_code, o.date_effet, o.document_id, o.decision_id,
                       e.matricule, e.nom, e.prenom,
                       STRING_AGG(pr.libelle, ' · ' ORDER BY pr.ordre, pr.id) AS pieces_manquantes,
                       COUNT(*) AS nombre_manquantes
                FROM operation_rh o
                JOIN employe e ON e.id = o.employe_id
                JOIN piece_requise pr ON pr.operation_code = o.operation_code AND pr.active AND pr.obligatoire
                LEFT JOIN operation_piece op ON op.operation_id = o.id AND op.piece_requise_id = pr.id
                WHERE op.id IS NULL AND (CAST(? AS INTEGER) IS NULL OR o.employe_id = ?)
                GROUP BY o.id, e.id
                ORDER BY o.date_effet DESC, o.id DESC
                LIMIT ?
                """, employeId, employeId, limite);
    }

    public int nombreOperationsIncompletes() {
        Integer nombre = jdbcTemplate.queryForObject("""
                SELECT COUNT(DISTINCT o.id)
                FROM operation_rh o
                JOIN piece_requise pr ON pr.operation_code = o.operation_code AND pr.active AND pr.obligatoire
                LEFT JOIN operation_piece op ON op.operation_id = o.id AND op.piece_requise_id = pr.id
                WHERE op.id IS NULL
                """, Integer.class);
        return nombre == null ? 0 : nombre;
    }
}
