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
     * Jours de congé acquis au jour donné : le nombre de jours par mois (réglage du
     * type CONGE) × les mois commencés depuis le 1er janvier, ou depuis l'embauche si
     * elle est dans l'année. Le mois en cours compte : 2,5 jours en janvier, 30 en décembre.
     * Remis à zéro chaque 1er janvier. e : l'agent, td : le type CONGE, jour : une date SQL.
     */
    static String acquisAu(String jour) {
        String debut = "GREATEST(date_trunc('year', " + jour + ")::date, e.date_embauche)";
        return "td.jours_conge_par_mois * (CASE WHEN " + debut + " > " + jour + " THEN 0 ELSE"
                + " (EXTRACT(YEAR FROM " + jour + ") - EXTRACT(YEAR FROM " + debut + ")) * 12"
                + " + EXTRACT(MONTH FROM " + jour + ") - EXTRACT(MONTH FROM " + debut + ") + 1 END)";
    }

    /** Solde de congé du jour d'un agent (e) : acquis moins pris dans l'année (recherche et point du jour). */
    public static final String SOLDE_CONGE = """
            (SELECT FLOOR(""" + acquisAu("CURRENT_DATE") + """
            )::int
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
                       """ + acquisAu("j.jour") + """
                 AS acquis,
                       COALESCE((SELECT SUM(c.jours) FROM conge c
                                 WHERE c.employe_id = e.id
                                   AND EXTRACT(YEAR FROM c.date_debut) = EXTRACT(YEAR FROM j.jour)), 0) AS pris
                FROM employe e
                CROSS JOIN type_document td
                CROSS JOIN (SELECT ?::date AS jour) j
                WHERE e.id = ? AND td.code = 'CONGE' AND td.jours_conge_par_mois IS NOT NULL
                """, d, employeId).stream().findFirst();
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
                  AND (""" + acquisAu("j.jour") + """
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
