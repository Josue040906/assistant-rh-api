package com.assistantrh.assistant_rh_api.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * Ce qui est engagé pour un agent : ses demandes ouvertes (sans réponse ou
 * acceptées) et ses décisions programmées, de la plus ancienne à la plus récente.
 */
@Repository
public class OperationsEngageesRepository {

    private final JdbcTemplate jdbcTemplate;

    public OperationsEngageesRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** nature (DEMANDE ou DECISION), id, operation, reference, statut, date_effet. */
    public List<Map<String, Object>> deLAgent(Integer employeId) {
        return jdbcTemplate.queryForList("""
                SELECT nature, id, operation, reference, statut, date_effet, suite_de
                FROM (
                    SELECT 'DEMANDE' AS nature, d.id, td.code AS operation, d.reference_document AS reference,
                           d.statut, d.date_effet, d.date_creation AS engagee_le,
                           (d.donnees->'suiteDe'->>'documentId')::bigint AS suite_de
                    FROM document d
                    JOIN type_document td ON td.id = d.type_document_id
                    WHERE d.employe_id = ? AND d.statut IN ('CREE', 'ACCEPTE')
                    UNION ALL
                    SELECT 'DECISION', dp.id, dp.type_code, dp.reference_acte,
                           dp.statut, dp.date_effet, dp.cree_le, NULL::bigint
                    FROM decision_programmee dp
                    WHERE dp.employe_id = ? AND dp.statut = 'PROGRAMMEE'
                ) engagees
                ORDER BY engagee_le, id
                """, employeId, employeId);
    }
}
