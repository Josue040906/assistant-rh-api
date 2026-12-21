package com.assistantrh.assistant_rh_api.repository;

import com.assistantrh.assistant_rh_api.model.Activite;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Repository
public class ActiviteRepository {

    private final JdbcTemplate jdbcTemplate;

    public ActiviteRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Integer enregistrerEtRetournerId(
            Integer acteurId, Integer employeId, String typeAction, String description
    ) {
        return jdbcTemplate.queryForObject("""
            INSERT INTO activite (acteur_id, employe_id, type_action, description)
            VALUES (?, ?, ?, ?) RETURNING id
            """, Integer.class, acteurId, employeId, typeAction, description);
    }

    /** limit null = toutes les activités. */
    public List<Activite> findByActeurId(Integer acteurId, Integer limit, int offset) {
        String sql = """
            SELECT
                a.id,
                a.acteur_id,
                a.employe_id,
                CASE a.type_action
                    WHEN 'CREATION_AGENT' THEN 'CREATION'
                    WHEN 'CREATION_COMPTE' THEN 'CREATION'
                    WHEN 'NOUVEAU_DOCUMENT' THEN 'CREATION'
                    WHEN 'MODIFICATION_AGENT' THEN 'MODIFICATION'
                    WHEN 'MODIFICATION_PROFIL' THEN 'MODIFICATION'
                    WHEN 'MODIFICATION_AFFECTATION' THEN 'MODIFICATION'
                    WHEN 'MODIFICATION_DOCUMENT' THEN 'MODIFICATION'
                    WHEN 'ARCHIVAGE_DOCUMENT' THEN 'MODIFICATION'
                    WHEN 'APPROBATION_COMPTE' THEN 'VALIDATION'
                    WHEN 'REFUS_COMPTE' THEN 'REFUS'
                    WHEN 'GENERATION_DOCUMENT' THEN 'GENERATION'
                    WHEN 'TELEVERSEMENT_PHOTO' THEN 'TELEVERSEMENT'
                    ELSE a.type_action
                END AS type_action,
                a.description,
                a.date_heure,
                ua.email AS acteur_email,
                ee.matricule AS employe_matricule,
                ee.nom AS employe_nom,
                ee.prenom AS employe_prenom
            FROM activite a
            LEFT JOIN utilisateur ua
                ON ua.id = a.acteur_id
            LEFT JOIN employe ee
                ON ee.id = a.employe_id
            WHERE a.acteur_id = ?
            ORDER BY a.date_heure DESC, a.id DESC
            LIMIT ? OFFSET ?
            """;

        return jdbcTemplate.query(
                sql,
                activiteRowMapper(),
                acteurId,
                // Valeur typée plutôt que null : pas d'ambiguïté de type JDBC.
                limit == null ? Long.MAX_VALUE : limit.longValue(),
                offset
        );
    }

    /**
     * Tous les comptes, avec l'agent qui les porte, leur nombre d'activités et
     * la date de la dernière : les plus récemment actifs d'abord.
     */
    public List<Map<String, Object>> utilisateursEtActivite() {
        return jdbcTemplate.queryForList("""
            SELECT
                u.id AS utilisateur_id,
                u.email,
                u.role,
                u.statut_compte,
                e.id AS employe_id,
                e.matricule,
                e.nom,
                e.prenom,
                e.photo,
                COUNT(a.id) AS nombre_activites,
                MAX(a.date_heure) AS derniere_activite
            FROM utilisateur u
            LEFT JOIN employe e ON e.user_id = u.id
            LEFT JOIN activite a ON a.acteur_id = u.id
            GROUP BY u.id, u.email, u.role, u.statut_compte, e.id, e.matricule, e.nom, e.prenom, e.photo
            ORDER BY MAX(a.date_heure) DESC NULLS LAST, e.nom, e.prenom, u.email
            """);
    }

    /** Un compte avec son agent, ou une liste vide s'il n'existe pas. */
    public List<Map<String, Object>> utilisateur(int utilisateurId) {
        return jdbcTemplate.queryForList("""
            SELECT u.id AS utilisateur_id, u.email, u.role, u.statut_compte,
                   e.id AS employe_id, e.matricule, e.nom, e.prenom, e.photo
            FROM utilisateur u
            LEFT JOIN employe e ON e.user_id = u.id
            WHERE u.id = ?
            """, utilisateurId);
    }

    private RowMapper<Activite> activiteRowMapper() {
        return (resultSet, rowNumber) -> {
            Timestamp dateHeure = resultSet.getTimestamp("date_heure");
            return new Activite(
                    resultSet.getLong("id"),
                    lireInteger(resultSet, "acteur_id"),
                    lireInteger(resultSet, "employe_id"),
                    resultSet.getString("type_action"),
                    resultSet.getString("description"),
                    dateHeure == null ? null : dateHeure.toLocalDateTime(),
                    resultSet.getString("acteur_email"),
                    resultSet.getString("employe_matricule"),
                    resultSet.getString("employe_nom"),
                    resultSet.getString("employe_prenom")
            );
        };
    }

    private Integer lireInteger(
            java.sql.ResultSet resultSet,
            String colonne
    ) throws java.sql.SQLException {
        Object valeur = resultSet.getObject(colonne);
        return valeur instanceof Number nombre
                ? Math.toIntExact(nombre.longValue())
                : null;
    }
}