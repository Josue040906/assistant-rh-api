package com.assistantrh.assistant_rh_api.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * Les divisions : le dernier niveau de l'organisation (direction > service >
 * division), celui où travaillent les agents.
 */
@Repository
public class DivisionRepository {

    private static final String SELECTION = """
            SELECT dv.id, dv.code, dv.nom, dv.description,
                   dv.service_id, s.code AS code_service, s.nom AS service,
                   s.direction_id, d.nom AS direction,
                   dv.responsable_poste_id,
                   (SELECT COUNT(*) FROM poste p WHERE p.division_id = dv.id) AS nombre_postes
            FROM division dv
            JOIN service s ON s.id = dv.service_id
            LEFT JOIN direction d ON d.id = s.direction_id
            """;

    private final JdbcTemplate jdbcTemplate;

    public DivisionRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Toutes les divisions, ou celles d'un service. */
    public List<Map<String, Object>> lister(Long serviceId) {
        return jdbcTemplate.queryForList(SELECTION + """
                WHERE (?::bigint IS NULL OR dv.service_id = ?)
                ORDER BY s.nom, dv.nom
                """, serviceId, serviceId);
    }

    public Map<String, Object> trouver(Long id) {
        List<Map<String, Object>> lignes = jdbcTemplate.queryForList(SELECTION + " WHERE dv.id = ?", id);
        return lignes.isEmpty() ? null : lignes.get(0);
    }

    public Map<String, Object> creer(String code, String nom, String description, Long serviceId) {
        return jdbcTemplate.queryForMap("""
                INSERT INTO division (code, nom, description, service_id)
                VALUES (?, ?, ?, ?)
                RETURNING id, code, nom, description, service_id, responsable_poste_id
                """, code, nom, description, serviceId);
    }

    public Map<String, Object> modifier(Long id, String code, String nom, String description, Long serviceId) {
        List<Map<String, Object>> lignes = jdbcTemplate.queryForList("""
                UPDATE division SET code = ?, nom = ?, description = ?, service_id = ?
                WHERE id = ?
                RETURNING id, code, nom, description, service_id, responsable_poste_id
                """, code, nom, description, serviceId, id);
        return lignes.isEmpty() ? null : lignes.get(0);
    }

    public boolean supprimer(Long id) {
        return jdbcTemplate.update("DELETE FROM division WHERE id = ?", id) > 0;
    }
}
