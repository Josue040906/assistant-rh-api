package com.assistantrh.assistant_rh_api.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Optional;

@Repository
public class RetraiteRepository {
    private final JdbcTemplate jdbcTemplate;

    public RetraiteRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Un départ autre que la retraite (démission, disponibilité…) : sa date et son motif, s'il y en a un. */
    public Optional<java.util.Map<String, Object>> departHorsRetraite(Integer employeId) {
        return jdbcTemplate.queryForList(
                "SELECT date_depart, motif FROM depart_agent WHERE employe_id = ? AND motif <> 'RETRAITE'",
                employeId).stream().findFirst();
    }

    public Optional<LocalDate> dateRetraite(Integer employeId) {
        return jdbcTemplate.queryForList(
                "SELECT date_retraite FROM employe WHERE id = ? AND date_retraite IS NOT NULL",
                LocalDate.class, employeId).stream().findFirst();
    }

    /**
     * L'agent part à la retraite ; son affectation et sa période de carrière en cours se ferment,
     * et le départ s'inscrit dans depart_agent.
     */
    public int enregistrerRetraite(Integer employeId, LocalDate dateEffet) {
        Date date = Date.valueOf(dateEffet);
        jdbcTemplate.update("""
                UPDATE affectation SET date_fin = GREATEST(date_debut, ?::date - 1)
                WHERE employe_id = ? AND date_fin IS NULL
                """, date, employeId);
        jdbcTemplate.update("""
                UPDATE historique_carriere SET date_fin = GREATEST(date_debut, ?::date - 1)
                WHERE employe_id = ? AND date_fin IS NULL
                """, date, employeId);
        int retraite = jdbcTemplate.update(
                "UPDATE employe SET date_retraite = ? WHERE id = ? AND date_retraite IS NULL",
                date, employeId);
        // La retraite est un départ : elle s'inscrit avec les autres (motif RETRAITE).
        if (retraite == 1) {
            jdbcTemplate.update("""
                    INSERT INTO depart_agent (employe_id, date_depart, motif)
                    VALUES (?, ?, 'RETRAITE')
                    ON CONFLICT (employe_id) DO NOTHING
                    """, employeId, date);
        }
        return retraite;
    }
}
