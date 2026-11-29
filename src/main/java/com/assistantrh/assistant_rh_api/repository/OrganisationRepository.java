package com.assistantrh.assistant_rh_api.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

@Repository
public class OrganisationRepository {

    private final JdbcTemplate jdbcTemplate;

    public OrganisationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Map<String, Object>> listerDirections(String query) {
        String sql = """
                SELECT d.id, d.nom, d.description,
                       COUNT(DISTINCT s.id) AS nombre_services,
                       COUNT(DISTINCT dv.id) AS nombre_divisions,
                       COUNT(DISTINCT p.id) AS nombre_postes
                FROM direction d
                LEFT JOIN service s ON s.direction_id = d.id
                LEFT JOIN division dv ON dv.service_id = s.id
                LEFT JOIN poste p ON p.service_id = s.id
                WHERE (CAST(? AS TEXT) IS NULL OR d.nom ILIKE ? OR COALESCE(d.description, '') ILIKE ?)
                GROUP BY d.id, d.nom, d.description
                ORDER BY d.nom
                """;
        String pattern = motif(query);
        return jdbcTemplate.queryForList(sql, query, pattern, pattern);
    }

    public Map<String, Object> obtenirDirection(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT d.id, d.nom, d.description,
                       COUNT(DISTINCT s.id) AS nombre_services,
                       COUNT(DISTINCT dv.id) AS nombre_divisions,
                       COUNT(DISTINCT p.id) AS nombre_postes
                FROM direction d
                LEFT JOIN service s ON s.direction_id = d.id
                LEFT JOIN division dv ON dv.service_id = s.id
                LEFT JOIN poste p ON p.service_id = s.id
                WHERE d.id = ?
                GROUP BY d.id, d.nom, d.description
                """, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<Map<String, Object>> listerServices(Long directionId, String query) {
        String pattern = motif(query);
        return jdbcTemplate.queryForList("""
                SELECT s.id, s.code, s.nom, s.description,
                       s.direction_id, d.nom AS direction,
                       COUNT(DISTINCT dv.id) AS nombre_divisions,
                       COUNT(DISTINCT p.id) AS nombre_postes
                FROM service s
                LEFT JOIN direction d ON d.id = s.direction_id
                LEFT JOIN division dv ON dv.service_id = s.id
                LEFT JOIN poste p ON p.service_id = s.id
                WHERE (CAST(? AS BIGINT) IS NULL OR s.direction_id = ?)
                  AND (CAST(? AS TEXT) IS NULL OR s.nom ILIKE ? OR s.code ILIKE ?
                       OR COALESCE(s.description, '') ILIKE ?)
                GROUP BY s.id, s.code, s.nom, s.description, s.direction_id, d.nom
                ORDER BY s.nom
                """, directionId, directionId, query, pattern, pattern, pattern);
    }

    public Map<String, Object> obtenirService(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT s.id, s.code, s.nom, s.description,
                       s.direction_id, d.nom AS direction,
                       COUNT(DISTINCT dv.id) AS nombre_divisions,
                       COUNT(DISTINCT p.id) AS nombre_postes
                FROM service s
                LEFT JOIN direction d ON d.id = s.direction_id
                LEFT JOIN division dv ON dv.service_id = s.id
                LEFT JOIN poste p ON p.service_id = s.id
                WHERE s.id = ?
                GROUP BY s.id, s.code, s.nom, s.description, s.direction_id, d.nom
                """, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<Map<String, Object>> listerPostes(Long serviceId, Long divisionId, String query) {
        String pattern = motif(query);
        return jdbcTemplate.queryForList("""
                SELECT p.id, p.intitule, p.description, p.service_id,
                       s.nom AS service, s.direction_id, d.nom AS direction,
                       p.division_id, dv.nom AS division,
                       COUNT(DISTINCT CASE WHEN
                           a.date_debut <= CURRENT_DATE
                           AND (a.date_fin IS NULL OR a.date_fin >= CURRENT_DATE)
                           THEN a.employe_id END) AS nombre_titulaires_actuels
                FROM poste p
                JOIN service s ON s.id = p.service_id
                LEFT JOIN direction d ON d.id = s.direction_id
                LEFT JOIN division dv ON dv.id = p.division_id
                LEFT JOIN affectation a ON a.poste_id = p.id AND a.service_id = s.id
                WHERE (CAST(? AS BIGINT) IS NULL OR p.service_id = ?)
                  AND (CAST(? AS BIGINT) IS NULL OR p.division_id = ?)
                  AND (CAST(? AS TEXT) IS NULL OR p.intitule ILIKE ?
                       OR COALESCE(p.description, '') ILIKE ?)
                GROUP BY p.id, p.intitule, p.description, p.service_id,
                         s.nom, s.direction_id, d.nom, p.division_id, dv.nom
                ORDER BY p.intitule
                """, serviceId, serviceId, divisionId, divisionId, query, pattern, pattern);
    }

    public Map<String, Object> obtenirPoste(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT p.id, p.intitule, p.description, p.service_id,
                       s.nom AS service, s.direction_id, d.nom AS direction,
                       p.division_id, dv.nom AS division,
                       COUNT(DISTINCT CASE WHEN
                           a.date_debut <= CURRENT_DATE
                           AND (a.date_fin IS NULL OR a.date_fin >= CURRENT_DATE)
                           THEN a.employe_id END) AS nombre_titulaires_actuels
                FROM poste p
                JOIN service s ON s.id = p.service_id
                LEFT JOIN direction d ON d.id = s.direction_id
                LEFT JOIN division dv ON dv.id = p.division_id
                LEFT JOIN affectation a ON a.poste_id = p.id AND a.service_id = s.id
                WHERE p.id = ?
                GROUP BY p.id, p.intitule, p.description, p.service_id,
                         s.nom, s.direction_id, d.nom, p.division_id, dv.nom
                """, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<Map<String, Object>> obtenirHierarchie(Long directionId) {
        return jdbcTemplate.queryForList("""
                SELECT d.id AS direction_id, COALESCE(d.nom, 'Services non rattachés') AS direction,
                       s.id AS service_id, s.code AS code_service,
                       s.nom AS service,
                       dv.id AS division_id, dv.nom AS division,
                       p.id AS poste_id, p.intitule AS poste,
                       COUNT(DISTINCT CASE WHEN
                           a.date_debut <= CURRENT_DATE
                           AND (a.date_fin IS NULL OR a.date_fin >= CURRENT_DATE)
                           THEN a.employe_id END) AS nombre_titulaires_actuels
                FROM direction d
                FULL JOIN service s ON s.direction_id = d.id
                LEFT JOIN poste p ON p.service_id = s.id
                LEFT JOIN division dv ON dv.id = p.division_id
                LEFT JOIN affectation a ON a.poste_id = p.id AND a.service_id = s.id
                WHERE (CAST(? AS BIGINT) IS NULL OR d.id = ?)
                GROUP BY d.id, d.nom, s.id, s.code, s.nom, dv.id, dv.nom, p.id, p.intitule
                ORDER BY d.nom NULLS LAST, s.nom, dv.nom NULLS FIRST, p.intitule
                """, directionId, directionId);
    }

    /** Les chefs désignés (directeurs, chefs de service et de division) et leur titulaire. */
    public List<Map<String, Object>> listerResponsables(Long directionId, Long serviceId, Long divisionId) {
        return jdbcTemplate.queryForList("""
                SELECT r.niveau, r.structure, p.id AS poste_id, p.intitule AS fonction,
                       s.id AS service_id, s.nom AS service,
                       d.id AS direction_id, d.nom AS direction,
                       dv.id AS division_id, dv.nom AS division,
                       e.id AS employe_id, e.matricule, e.nom, e.prenom,
                       a.date_debut
                FROM responsabilite r
                JOIN poste p ON p.id = r.poste_id
                JOIN service s ON s.id = p.service_id
                LEFT JOIN direction d ON d.id = s.direction_id
                LEFT JOIN division dv ON dv.id = r.division_id
                LEFT JOIN affectation a ON a.poste_id = p.id AND a.date_fin IS NULL
                LEFT JOIN employe e ON e.id = a.employe_id AND agent_en_activite(e.id)
                WHERE (CAST(? AS BIGINT) IS NULL OR r.direction_id = ?)
                  AND (CAST(? AS BIGINT) IS NULL OR r.service_id = ?)
                  AND (CAST(? AS BIGINT) IS NULL OR r.division_id = ?)
                ORDER BY d.nom, r.rang, s.nom, dv.nom
                """, directionId, directionId, serviceId, serviceId, divisionId, divisionId);
    }

    public List<Map<String, Object>> listerDivisions(Long serviceId, String query) {
        String pattern = motif(query);
        return jdbcTemplate.queryForList("""
                SELECT dv.id, dv.code, dv.nom, dv.description,
                       s.id AS service_id, s.nom AS service, d.id AS direction_id, d.nom AS direction,
                       COUNT(DISTINCT p.id) AS nombre_postes
                FROM division dv
                JOIN service s ON s.id = dv.service_id
                LEFT JOIN direction d ON d.id = s.direction_id
                LEFT JOIN poste p ON p.division_id = dv.id
                WHERE (CAST(? AS BIGINT) IS NULL OR dv.service_id = ?)
                  AND (CAST(? AS TEXT) IS NULL OR dv.nom ILIKE ? OR dv.code ILIKE ?
                       OR COALESCE(dv.description, '') ILIKE ?)
                GROUP BY dv.id, dv.code, dv.nom, dv.description, s.id, s.nom, d.id, d.nom
                ORDER BY s.nom, dv.nom
                """, serviceId, serviceId, query, pattern, pattern, pattern);
    }

    public Map<String, Object> obtenirDivision(Long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT dv.id, dv.code, dv.nom, dv.description,
                       s.id AS service_id, s.nom AS service, d.id AS direction_id, d.nom AS direction,
                       COUNT(DISTINCT p.id) AS nombre_postes
                FROM division dv
                JOIN service s ON s.id = dv.service_id
                LEFT JOIN direction d ON d.id = s.direction_id
                LEFT JOIN poste p ON p.division_id = dv.id
                WHERE dv.id = ?
                GROUP BY dv.id, dv.code, dv.nom, dv.description, s.id, s.nom, d.id, d.nom
                """, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    // ---------------------------------------------------------------- arbre complet
    public List<Map<String, Object>> structureDirections() {
        return jdbcTemplate.queryForList(
                "SELECT id, nom, description, responsable_poste_id FROM direction ORDER BY nom");
    }

    public List<Map<String, Object>> structureServices() {
        return jdbcTemplate.queryForList(
                "SELECT id, code, nom, description, direction_id, responsable_poste_id FROM service ORDER BY nom");
    }

    public List<Map<String, Object>> structureDivisions() {
        return jdbcTemplate.queryForList(
                "SELECT id, code, nom, description, service_id, responsable_poste_id FROM division ORDER BY nom");
    }

    /** Chaque poste, ses places et ses titulaires en activité (une ligne par titulaire, ou une seule si aucun). */
    public List<Map<String, Object>> structurePostes() {
        return jdbcTemplate.queryForList("""
                SELECT p.id, p.intitule, p.service_id, p.division_id, p.nombre_places,
                       r.niveau AS dirige_niveau,
                       e.id AS employe_id, e.nom, e.prenom, e.matricule, e.photo
                FROM poste p
                LEFT JOIN responsabilite r ON r.poste_id = p.id
                LEFT JOIN affectation a ON a.poste_id = p.id AND a.date_fin IS NULL
                     AND EXISTS (SELECT 1 FROM employe ea WHERE ea.id = a.employe_id AND agent_en_activite(ea.id))
                LEFT JOIN employe e ON e.id = a.employe_id
                ORDER BY p.id, a.date_debut DESC
                """);
    }

    public long compterDirections() {
        Long value = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM direction", Long.class);
        return value == null ? 0 : value;
    }

    public long compterDivisions(Long directionId, Long serviceId) {
        Long value = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM division dv JOIN service s ON s.id = dv.service_id
                WHERE (CAST(? AS BIGINT) IS NULL OR s.direction_id = ?)
                  AND (CAST(? AS BIGINT) IS NULL OR s.id = ?)
                """, Long.class, directionId, directionId, serviceId, serviceId);
        return value == null ? 0 : value;
    }

    public long compterServices(Long directionId) {
        Long value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM service WHERE (CAST(? AS BIGINT) IS NULL OR direction_id = ?)",
                Long.class, directionId, directionId);
        return value == null ? 0 : value;
    }

    public long compterPostes(Long directionId, Long serviceId) {
        Long value = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM poste p
                JOIN service s ON s.id = p.service_id
                WHERE (CAST(? AS BIGINT) IS NULL OR s.direction_id = ?)
                  AND (CAST(? AS BIGINT) IS NULL OR s.id = ?)
                """, Long.class, directionId, directionId, serviceId, serviceId);
        return value == null ? 0 : value;
    }

    public long compterEmployes(Long directionId, Long serviceId, Long divisionId) {
        Long value = jdbcTemplate.queryForObject("""
                SELECT COUNT(DISTINCT a.employe_id)
                FROM affectation a
                JOIN service s ON s.id = a.service_id
                JOIN poste p ON p.id = a.poste_id
                WHERE a.date_debut <= CURRENT_DATE
                  AND (a.date_fin IS NULL OR a.date_fin >= CURRENT_DATE)
                  AND (CAST(? AS BIGINT) IS NULL OR s.direction_id = ?)
                  AND (CAST(? AS BIGINT) IS NULL OR s.id = ?)
                  AND (CAST(? AS BIGINT) IS NULL OR p.division_id = ?)
                """, Long.class, directionId, directionId, serviceId, serviceId, divisionId, divisionId);
        return value == null ? 0 : value;
    }

    private String motif(String query) {
        return query == null || query.isBlank() ? null : "%" + query.trim() + "%";
    }
}
