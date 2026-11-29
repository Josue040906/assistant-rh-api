package com.assistantrh.assistant_rh_api.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Les départs des agents (table depart_agent). */
@Repository
public class DepartRepository {

    private final JdbcTemplate jdbcTemplate;

    public DepartRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<Map<String, Object>> departDe(Integer employeId) {
        return jdbcTemplate.queryForList("""
                SELECT employe_id, date_depart, motif, reference_acte, observation, saisi_le
                FROM depart_agent WHERE employe_id = ?
                """, employeId).stream().findFirst();
    }

    /** L'embauche de l'agent, s'il existe. */
    public Optional<LocalDate> dateEmbauche(Integer employeId) {
        return jdbcTemplate.queryForList("SELECT date_embauche FROM employe WHERE id = ?", LocalDate.class, employeId)
                .stream().findFirst();
    }

    /**
     * Le départ : l'affectation et la période de carrière en cours se ferment la
     * veille, le plan de relève qui le désignait comme successeur est retiré.
     */
    public void enregistrer(Integer employeId, LocalDate dateDepart, String motif, String referenceActe,
                            String observation, Integer acteurId) {
        Date date = Date.valueOf(dateDepart);
        jdbcTemplate.update("""
                UPDATE affectation SET date_fin = GREATEST(date_debut, ?::date - 1)
                WHERE employe_id = ? AND date_fin IS NULL
                """, date, employeId);
        jdbcTemplate.update("""
                UPDATE historique_carriere SET date_fin = GREATEST(date_debut, ?::date - 1)
                WHERE employe_id = ? AND date_fin IS NULL
                """, date, employeId);
        jdbcTemplate.update("DELETE FROM plan_releve WHERE successeur_id = ?", employeId);
        jdbcTemplate.update("""
                INSERT INTO depart_agent (employe_id, date_depart, motif, reference_acte, observation, saisi_par)
                VALUES (?, ?, ?, ?, ?, ?)
                """, employeId, date, motif, referenceActe, observation, acteurId);
    }

    /** Les départs d'une période (bornes incluses), pour les tableaux et les statistiques. */
    public List<Map<String, Object>> departs(LocalDate du, LocalDate au) {
        return jdbcTemplate.queryForList("""
                SELECT d.employe_id, d.date_depart, d.motif, e.matricule, e.nom, e.prenom
                FROM depart_agent d JOIN employe e ON e.id = d.employe_id
                WHERE (?::date IS NULL OR d.date_depart >= ?) AND (?::date IS NULL OR d.date_depart <= ?)
                ORDER BY d.date_depart
                """, du, du, au, au);
    }
}
