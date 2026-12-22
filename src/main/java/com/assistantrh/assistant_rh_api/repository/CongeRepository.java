package com.assistantrh.assistant_rh_api.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class CongeRepository {
    /**
     * Jours de congé acquis à un jour donné : le rythme mensuel (donnée du type
     * CONGE) × les mois complets écoulés depuis le 1er janvier de ce jour, ou
     * depuis l'embauche si elle est plus récente. Remis à zéro chaque 1er janvier.
     * e : l'agent, td : le type de document CONGE, ? : le jour.
     */
    static final String ACQUIS = """
            td.jours_conge_par_mois * GREATEST(0,
                EXTRACT(YEAR FROM age(?::date, GREATEST(date_trunc('year', ?::date)::date, e.date_embauche))) * 12
                + EXTRACT(MONTH FROM age(?::date, GREATEST(date_trunc('year', ?::date)::date, e.date_embauche))))""";

    /**
     * Solde de congé du jour d'un agent (e) — une seule définition, partagée par la
     * recherche et le point du jour.
     * Solde de congé du jour : acquis dans l'année moins pris dans l'année (droits remis à zéro au 1er janvier). */
    public static final String SOLDE_CONGE = """
            (SELECT FLOOR(td.jours_conge_par_mois * GREATEST(0,
                        EXTRACT(YEAR FROM age(CURRENT_DATE, GREATEST(date_trunc('year', CURRENT_DATE)::date, e.date_embauche))) * 12
                        + EXTRACT(MONTH FROM age(CURRENT_DATE, GREATEST(date_trunc('year', CURRENT_DATE)::date, e.date_embauche)))))::int
                    - COALESCE((SELECT SUM(cg.jours) FROM conge cg WHERE cg.employe_id = e.id
                                  AND EXTRACT(YEAR FROM cg.date_debut) = EXTRACT(YEAR FROM CURRENT_DATE)), 0)
             FROM type_document td WHERE td.code = 'CONGE')""";

    private final JdbcTemplate jdbcTemplate;

    public CongeRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** Acquis et pris dans l'année de ce jour, et le rythme mensuel ; vide si l'agent n'existe pas. */
    public Optional<Map<String, Object>> droits(Integer employeId, LocalDate jour) {
        Date d = Date.valueOf(jour);
        return jdbcTemplate.queryForList("""
                SELECT td.jours_conge_par_mois AS jours_par_mois,
                       """ + ACQUIS + """
                 AS acquis,
                       COALESCE((SELECT SUM(c.jours) FROM conge c
                                 WHERE c.employe_id = e.id
                                   AND EXTRACT(YEAR FROM c.date_debut) = EXTRACT(YEAR FROM ?::date)), 0) AS pris
                FROM employe e
                CROSS JOIN type_document td
                WHERE e.id = ? AND td.code = 'CONGE' AND td.jours_conge_par_mois IS NOT NULL
                """, d, d, d, d, d, employeId).stream().findFirst();
    }

    /** Les congés de l'agent qui touchent cette année, du plus récent au plus ancien. */
    public List<Map<String, Object>> congesDeLAnnee(Integer employeId, int annee) {
        return jdbcTemplate.queryForList("""
                SELECT c.id, c.date_debut, c.date_fin, c.jours, d.reference_document
                FROM conge c
                LEFT JOIN document d ON d.id = c.document_id
                WHERE c.employe_id = ? AND EXTRACT(YEAR FROM c.date_debut) = ?
                ORDER BY c.date_debut DESC
                """, employeId, annee);
    }

    /** Tous les congés de l'agent, du plus récent au plus ancien : leurs pièces se suivent depuis cette liste. */
    public List<Map<String, Object>> congesDeLAgent(Integer employeId) {
        return jdbcTemplate.queryForList("""
                SELECT c.id, c.date_debut, c.date_fin, c.jours, d.reference_document
                FROM conge c
                LEFT JOIN document d ON d.id = c.document_id
                WHERE c.employe_id = ?
                ORDER BY c.date_debut DESC, c.id DESC
                """, employeId);
    }

    /**
     * Les congés accordés qui n'ont pas encore commencé (demandes acceptées, appliquées à leur
     * premier jour) : leurs jours ne sont plus disponibles pour un autre congé de la même année.
     */
    public List<Map<String, Object>> congesReserves(Integer employeId, int annee) {
        return jdbcTemplate.queryForList("""
                SELECT d.reference_document,
                       (d.donnees ->> 'dateDebut')::date AS date_debut,
                       (d.donnees ->> 'dateFin')::date - (d.donnees ->> 'dateDebut')::date + 1 AS jours
                FROM document d
                JOIN type_document td ON td.id = d.type_document_id
                WHERE d.employe_id = ? AND td.code = 'CONGE' AND d.statut = 'ACCEPTE'
                  AND (d.donnees ->> 'dateDebut')::date >= CURRENT_DATE
                  AND EXTRACT(YEAR FROM (d.donnees ->> 'dateDebut')::date) = ?
                ORDER BY 2
                """, employeId, annee);
    }

    /**
     * Les jours, d'aujourd'hui à la fin de l'année suivante, où un congé de cette durée peut
     * commencer : acquis moins pris moins réservé suffisant, dans une seule année, sans chevaucher
     * un congé pris ni une demande de congé en cours.
     */
    public List<LocalDate> joursPossibles(Integer employeId, int jours) {
        return jdbcTemplate.queryForList("""
                SELECT j.jour
                FROM employe e
                CROSS JOIN type_document td
                CROSS JOIN LATERAL (
                    SELECT g::date AS jour
                    FROM generate_series(CURRENT_DATE,
                         date_trunc('year', CURRENT_DATE) + INTERVAL '2 years' - INTERVAL '1 day', INTERVAL '1 day') g
                ) j
                WHERE e.id = ? AND td.code = 'CONGE' AND td.jours_conge_par_mois IS NOT NULL
                  AND EXTRACT(YEAR FROM j.jour) = EXTRACT(YEAR FROM j.jour + (? - 1))
                  AND (""" + ACQUIS.replace("?::date", "j.jour") + """
                )
                      - COALESCE((SELECT SUM(c.jours) FROM conge c WHERE c.employe_id = e.id
                                   AND EXTRACT(YEAR FROM c.date_debut) = EXTRACT(YEAR FROM j.jour)), 0)
                      - COALESCE((SELECT SUM((d.donnees ->> 'dateFin')::date - (d.donnees ->> 'dateDebut')::date + 1)
                                  FROM document d JOIN type_document t ON t.id = d.type_document_id
                                  WHERE d.employe_id = e.id AND t.code = 'CONGE' AND d.statut = 'ACCEPTE'
                                    AND (d.donnees ->> 'dateDebut')::date >= CURRENT_DATE
                                    AND (d.donnees ->> 'dateDebut')::date < j.jour
                                    AND EXTRACT(YEAR FROM (d.donnees ->> 'dateDebut')::date) = EXTRACT(YEAR FROM j.jour)), 0)
                      >= ?
                  AND NOT EXISTS (SELECT 1 FROM conge c WHERE c.employe_id = e.id
                                   AND c.date_debut <= j.jour + (? - 1) AND c.date_fin >= j.jour)
                  AND NOT EXISTS (SELECT 1 FROM document d JOIN type_document t ON t.id = d.type_document_id
                                  WHERE d.employe_id = e.id AND t.code = 'CONGE' AND d.statut IN ('CREE', 'ACCEPTE')
                                    AND (d.donnees ->> 'dateDebut')::date <= j.jour + (? - 1)
                                    AND (d.donnees ->> 'dateFin')::date >= j.jour)
                ORDER BY j.jour
                """, LocalDate.class, employeId, jours, jours, jours, jours);
    }

    /** Fin du congé en cours aujourd'hui, s'il y en a un. */
    public Optional<LocalDate> enCongeJusquau(Integer employeId) {
        return jdbcTemplate.queryForList("""
                SELECT MAX(date_fin) FROM conge
                WHERE employe_id = ? AND CURRENT_DATE BETWEEN date_debut AND date_fin
                HAVING MAX(date_fin) IS NOT NULL
                """, LocalDate.class, employeId).stream().findFirst();
    }

    public boolean chevauche(Integer employeId, LocalDate debut, LocalDate fin) {
        Integer n = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM conge
                WHERE employe_id = ? AND date_debut <= ? AND date_fin >= ?
                """, Integer.class, employeId, Date.valueOf(fin), Date.valueOf(debut));
        return n != null && n > 0;
    }

    public int enregistrer(Integer employeId, Long documentId, LocalDate debut, LocalDate fin, int jours) {
        return jdbcTemplate.update("""
                INSERT INTO conge (employe_id, document_id, date_debut, date_fin, jours)
                VALUES (?, ?, ?, ?, ?)
                """, employeId, documentId, Date.valueOf(debut), Date.valueOf(fin), jours);
    }
}
