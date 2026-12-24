package com.assistantrh.assistant_rh_api.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

/**
 * Les responsables : chaque direction, service et division désigne le poste de
 * son chef (vue responsabilite) ; le chef est l'agent en activité qui occupe ce
 * poste. Une seule façon de reconnaître un chef dans l'application.
 */
@Repository
public class ResponsableRepository {

    /** Le titulaire en activité du poste r.poste_id (alias « t »), s'il y en a un. */
    static final String TITULAIRE = """
            LEFT JOIN LATERAL (
                SELECT e.id, e.matricule, e.nom, e.prenom, e.photo
                FROM affectation a JOIN employe e ON e.id = a.employe_id
                WHERE a.poste_id = r.poste_id AND a.date_fin IS NULL AND agent_en_activite(e.id)
                ORDER BY a.date_debut DESC, a.id DESC
                LIMIT 1
            ) t ON TRUE
            """;

    private final JdbcTemplate jdbcTemplate;

    public ResponsableRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Les chefs d'un agent, du plus proche au plus haut : chef de sa division, chef
     * de son service, directeur, Directeur Général. Un chef ne se compte pas lui-même (le chef d'une
     * division a pour chefs son chef de service et son directeur) ; un directeur n'a
     * pas de chef de service ; le Directeur Général n'a pas de chef. Un poste de
     * chef sans titulaire est rendu avec employe_id vide (poste libre).
     * « fonction » est écrite comme dans les lettres (« Chef de la Division … »).
     */
    public List<Map<String, Object>> chefsDe(Integer employeId) {
        return jdbcTemplate.queryForList("""
                WITH ag AS (
                    SELECT a.poste_id, p.division_id, p.service_id, s.direction_id
                    FROM affectation a
                    JOIN poste p ON p.id = a.poste_id
                    JOIN service s ON s.id = p.service_id
                    WHERE a.employe_id = ? AND a.date_fin IS NULL
                    ORDER BY a.date_debut DESC, a.id DESC
                    LIMIT 1
                ), moi AS (
                    SELECT r.niveau FROM responsabilite r JOIN ag ON ag.poste_id = r.poste_id
                )
                SELECT r.niveau, r.structure_id, r.structure, r.poste_id, p.intitule AS poste,
                       """ + DocumentRhRepository.FONCTION_POSTE + """
                 AS fonction,
                       t.id AS employe_id, t.matricule, t.nom, t.prenom, t.photo
                FROM responsabilite r
                CROSS JOIN ag
                JOIN poste p ON p.id = r.poste_id
                LEFT JOIN service s ON s.id = p.service_id
                LEFT JOIN direction di ON di.id = s.direction_id
                """ + TITULAIRE + """
                WHERE r.poste_id <> ag.poste_id
                  AND NOT EXISTS (SELECT 1 FROM moi WHERE moi.niveau = 'GENERALE')
                  AND (r.niveau = 'GENERALE'
                    OR (r.niveau = 'DIVISION' AND r.division_id = ag.division_id)
                    OR (r.niveau = 'SERVICE' AND r.service_id = ag.service_id
                        AND NOT EXISTS (SELECT 1 FROM moi WHERE moi.niveau = 'DIRECTION'))
                    OR (r.niveau = 'DIRECTION' AND r.direction_id = ag.direction_id))
                ORDER BY r.rang DESC
                """, employeId);
    }

    /**
     * La DGBF et son Directeur Général : sigle, nom, poste et titulaire en activité
     * (poste_id vide si aucun poste n'est désigné, employe_id vide si le poste est libre).
     */
    public java.util.Optional<Map<String, Object>> directeurGeneral() {
        return jdbcTemplate.queryForList("""
                SELECT o.sigle, o.nom AS organisation, r.poste_id, p.intitule AS poste,
                       t.id AS employe_id, t.matricule, t.nom, t.prenom, t.photo
                FROM organisation o
                LEFT JOIN responsabilite r ON r.niveau = 'GENERALE'
                LEFT JOIN poste p ON p.id = r.poste_id
                """ + TITULAIRE + """
                """).stream().findFirst();
    }

    /** Ce que l'agent dirige lui-même (niveau et structure), s'il occupe un poste de responsable. */
    public List<Map<String, Object>> dirigePar(Integer employeId) {
        return jdbcTemplate.queryForList("""
                SELECT r.niveau, r.structure_id, r.structure
                FROM affectation a
                JOIN responsabilite r ON r.poste_id = a.poste_id
                WHERE a.employe_id = ? AND a.date_fin IS NULL
                """, employeId);
    }

    /** Tous les responsables désignés, avec leur titulaire (filtres facultatifs). */
    public List<Map<String, Object>> lister(Long directionId, Long serviceId, Long divisionId) {
        return jdbcTemplate.queryForList("""
                SELECT r.niveau, r.structure_id, r.structure, r.direction_id, d.nom AS direction,
                       r.service_id, s.nom AS service, r.division_id,
                       r.poste_id, p.intitule AS fonction,
                       t.id AS employe_id, t.matricule, t.nom, t.prenom
                FROM responsabilite r
                JOIN poste p ON p.id = r.poste_id
                LEFT JOIN direction d ON d.id = r.direction_id
                LEFT JOIN service s ON s.id = r.service_id
                """ + TITULAIRE + """
                WHERE (?::bigint IS NULL OR r.direction_id = ?)
                  AND (?::bigint IS NULL OR r.service_id = ?)
                  AND (?::bigint IS NULL OR r.division_id = ?)
                ORDER BY d.nom, r.rang, s.nom, r.structure
                """, directionId, directionId, serviceId, serviceId, divisionId, divisionId);
    }

    /** Le rattachement d'un poste (service, direction du service, division), ou rien. */
    public Map<String, Object> rattachement(Long posteId) {
        List<Map<String, Object>> lignes = jdbcTemplate.queryForList("""
                SELECT p.id, p.intitule, p.service_id, p.division_id, s.direction_id,
                       (SELECT r.structure FROM responsabilite r WHERE r.poste_id = p.id LIMIT 1) AS dirige_deja
                FROM poste p JOIN service s ON s.id = p.service_id
                WHERE p.id = ?
                """, posteId);
        return lignes.isEmpty() ? null : lignes.get(0);
    }

    /** Le poste qui dirige actuellement cette structure, s'il y en a un. */
    public Long posteResponsable(String table, Long id) {
        List<Long> lignes = jdbcTemplate.queryForList(
                "SELECT responsable_poste_id FROM " + table(table) + " WHERE id = ?", Long.class, id);
        return lignes.isEmpty() ? null : lignes.get(0);
    }

    public boolean structureExiste(String table, Long id) {
        Boolean existe = jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM " + table(table) + " WHERE id = ?)", Boolean.class, id);
        return Boolean.TRUE.equals(existe);
    }

    /** Le service d'une division, ou la direction d'un service. */
    public Long parent(String table, Long id) {
        String colonne = "division".equals(table(table)) ? "service_id" : "direction_id";
        List<Long> lignes = jdbcTemplate.queryForList(
                "SELECT " + colonne + " FROM " + table(table) + " WHERE id = ?", Long.class, id);
        return lignes.isEmpty() ? null : lignes.get(0);
    }

    /** Désigne (ou retire, posteId null) le poste du responsable de cette structure. */
    /** « Hasina RAKOTO (stagiaire) » : un occupant actuel du poste qui ne peut pas diriger, s'il y en a un. */
    public java.util.Optional<String> occupantNePouvantDiriger(Long posteId) {
        return jdbcTemplate.queryForList("""
                SELECT concat_ws(' ', e.prenom, e.nom) || ' (' || lower(te.nom) || ')'
                FROM affectation a
                JOIN employe e ON e.id = a.employe_id
                JOIN type_emploi te ON te.id = e.type_emploi_id
                WHERE a.poste_id = ? AND a.date_fin IS NULL AND NOT te.peut_diriger
                LIMIT 1
                """, String.class, posteId).stream().findFirst();
    }

    public boolean designer(String table, Long id, Long posteId) {
        return jdbcTemplate.update(
                "UPDATE " + table(table) + " SET responsable_poste_id = ? WHERE id = ?", posteId, id) == 1;
    }

    /** Seuls ces trois noms de table sont acceptés (jamais une valeur venue de la requête). */
    private static String table(String table) {
        return switch (table) {
            case "direction", "service", "division" -> table;
            default -> throw new IllegalArgumentException("Structure inconnue : " + table);
        };
    }
}
