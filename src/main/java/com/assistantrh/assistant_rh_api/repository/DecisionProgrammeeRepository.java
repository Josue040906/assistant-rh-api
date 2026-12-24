package com.assistantrh.assistant_rh_api.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Décisions signées dont la date d'effet est à venir : elles attendent leur
 * jour pour être appliquées. Les notifications qui les accompagnent vont au
 * Service du Personnel.
 */
@Repository
public class DecisionProgrammeeRepository {

    private static final String COLONNES = """
            SELECT dp.id, dp.type_code, dp.employe_id, dp.date_effet, dp.reference_acte,
                   dp.donnees::text AS donnees, dp.statut, dp.motif, dp.cree_par, dp.cree_le,
                   dp.traitee_le, e.matricule, BTRIM(CONCAT_WS(' ', e.prenom, e.nom)) AS agent
            FROM decision_programmee dp
            JOIN employe e ON e.id = dp.employe_id
            """;

    /** Destinataires des alertes : les comptes actifs du Service du Personnel. */
    private static final String SPERS = """
            SELECT u.id FROM utilisateur u
            WHERE u.statut_compte = 'ACTIF' AND u.role IN ('SPERS_AGENT', 'SPERS_CHEF')
            """;

    /** Libellé d'une opération dans les messages. */
    private static final String LIBELLE = """
            CASE dp.type_code
                WHEN 'AVANCEMENT' THEN 'Avancement d''échelon'
                WHEN 'TITULARISATION' THEN 'Titularisation'
                WHEN 'RECLASSEMENT' THEN 'Reclassement'
                WHEN 'RETROGRADATION' THEN 'Rétrogradation'
                WHEN 'MUTATION' THEN 'Mutation'
                WHEN 'RETRAITE' THEN 'Départ à la retraite'
                ELSE 'Départ'
            END
            """;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public DecisionProgrammeeRepository(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public long inserer(String typeCode, Integer employeId, LocalDate dateEffet, String referenceActe,
                        Map<String, Object> donnees, Integer creePar) {
        Long id = jdbcTemplate.queryForObject("""
                INSERT INTO decision_programmee (type_code, employe_id, date_effet, reference_acte, donnees, cree_par)
                VALUES (?, ?, ?, ?, ?::jsonb, ?)
                RETURNING id
                """, Long.class, typeCode, employeId, Date.valueOf(dateEffet), referenceActe,
                json(donnees), creePar);
        return id == null ? 0 : id;
    }

    public Optional<Map<String, Object>> trouver(long id) {
        return jdbcTemplate.queryForList(COLONNES + " WHERE dp.id = ?", id)
                .stream().findFirst().map(this::lire);
    }

    /** Les décisions de l'agent : programmées d'abord, puis les plus récentes. */
    public List<Map<String, Object>> pourAgent(Integer employeId) {
        return jdbcTemplate.queryForList(COLONNES + """
                WHERE dp.employe_id = ?
                ORDER BY (dp.statut = 'PROGRAMMEE') DESC, dp.date_effet DESC, dp.id DESC
                LIMIT 50
                """, employeId).stream().map(this::lire).toList();
    }

    /**
     * Les décisions encore programmées, de l'agent donné ou de tous, dont le jour
     * d'effet est dans la période (bornes incluses, chacune facultative) ; les plus
     * proches d'abord, avec le libellé de l'opération.
     */
    public List<Map<String, Object>> programmees(Integer employeId, LocalDate du, LocalDate au) {
        String colonnes = COLONNES.replace("FROM decision_programmee dp",
                ", " + LIBELLE + " AS operation\n            FROM decision_programmee dp");
        return jdbcTemplate.queryForList(colonnes + """
                WHERE dp.statut = 'PROGRAMMEE'
                  AND (?::integer IS NULL OR dp.employe_id = ?)
                  AND (?::date IS NULL OR dp.date_effet >= ?)
                  AND (?::date IS NULL OR dp.date_effet <= ?)
                ORDER BY dp.date_effet, dp.id
                """, employeId, employeId, jour(du), jour(du), jour(au), jour(au))
                .stream().map(this::lire).toList();
    }

    private static Date jour(LocalDate date) {
        return date == null ? null : Date.valueOf(date);
    }

    /** Les décisions programmées dont le jour d'effet est arrivé. */
    public List<Map<String, Object>> aEcheance(LocalDate jour) {
        return jdbcTemplate.queryForList(COLONNES + """
                WHERE dp.statut = 'PROGRAMMEE' AND dp.date_effet <= ?
                ORDER BY dp.date_effet, dp.id
                """, Date.valueOf(jour)).stream().map(this::lire).toList();
    }

    /** Clôt une décision encore programmée ; false si elle ne l'est plus. */
    public boolean cloturer(long id, String statut, String motif, Integer traiteePar) {
        return jdbcTemplate.update("""
                UPDATE decision_programmee
                SET statut = ?, motif = ?, traitee_par = ?, traitee_le = now()
                WHERE id = ? AND statut = 'PROGRAMMEE'
                """, statut, motif, traiteePar, id) == 1;
    }

    /** Les demandes acceptées dont le jour d'effet est arrivé, avec qui a saisi leur réponse. */
    public List<Map<String, Object>> demandesAEcheance(LocalDate jour) {
        return jdbcTemplate.queryForList("""
                SELECT d.id, d.decision_saisie_par, d.date_effet, t.code AS type_code, d.employe_id,
                       NULLIF(d.donnees -> 'situationDemandee' ->> 'posteId', '')::int AS poste_vise
                FROM document d
                JOIN type_document t ON t.id = d.type_document_id
                WHERE d.statut = 'ACCEPTE' AND d.date_effet IS NOT NULL AND d.date_effet <= ?
                ORDER BY d.date_effet, d.id
                """, Date.valueOf(jour));
    }

    /** Résultat d'une décision programmée : appliquée ou en échec. */
    public int notifierResultat(long id, boolean appliquee, String raison) {
        return jdbcTemplate.update("""
                INSERT INTO notification (destinataire_id, type, titre, message, employe_id, cle_deduplication)
                SELECT dest.id, ?, ?,
                       CONCAT(""" + LIBELLE + """
                              , ' de ', BTRIM(CONCAT_WS(' ', e.prenom, e.nom)), ' (', e.matricule, ')',
                              ' au ', TO_CHAR(dp.date_effet, 'DD/MM/YYYY'), ' : ', ?),
                       dp.employe_id,
                       CONCAT(?, dp.id)
                FROM decision_programmee dp
                JOIN employe e ON e.id = dp.employe_id
                CROSS JOIN (""" + SPERS + """
                ) dest
                WHERE dp.id = ?
                ON CONFLICT (destinataire_id, cle_deduplication) DO NOTHING
                """,
                appliquee ? "DECISION_APPLIQUEE" : "DECISION_ECHEC",
                appliquee ? "Décision appliquée" : "Décision non appliquée",
                appliquee ? "décision appliquée automatiquement." : raison + " La décision n'a pas été appliquée.",
                appliquee ? "decision-appliquee:" : "decision-echec:",
                id);
    }

    /** Une demande acceptée que l'application automatique n'a pas pu appliquer. */
    public int notifierDemandeNonAppliquee(long documentId, String raison) {
        return jdbcTemplate.update("""
                INSERT INTO notification (destinataire_id, type, titre, message, employe_id, cle_deduplication)
                SELECT dest.id, 'DECISION_ECHEC', 'Demande non appliquée',
                       CONCAT(d.objet, ' ', d.reference_document, ' (effet au ', TO_CHAR(d.date_effet, 'DD/MM/YYYY'),
                              ') : ', ?, ' Elle n''a pas été appliquée.'),
                       d.employe_id,
                       CONCAT('document-echec:', d.id)
                FROM document d
                CROSS JOIN (""" + SPERS + """
                ) dest
                WHERE d.id = ?
                ON CONFLICT (destinataire_id, cle_deduplication) DO NOTHING
                """, raison, documentId);
    }

    /**
     * Rappels avant l'effet : un mois avant (de J-30 à J-8) puis une semaine
     * avant (de J-7 à la veille), pour les décisions programmées et les
     * demandes acceptées. Chaque rappel n'est envoyé qu'une fois.
     */
    public int creerRappels(LocalDate jour) {
        Date aujourdhui = Date.valueOf(jour);
        int decisions = jdbcTemplate.update("""
                INSERT INTO notification (destinataire_id, type, titre, message, employe_id, cle_deduplication)
                SELECT dest.id, 'DECISION_PROCHE',
                       CASE WHEN dp.date_effet - ?::date <= 7 THEN 'Décision dans moins d''une semaine'
                            ELSE 'Décision dans moins d''un mois' END,
                       CONCAT(""" + LIBELLE + """
                              , ' de ', BTRIM(CONCAT_WS(' ', e.prenom, e.nom)), ' (', e.matricule, ')',
                              ' : date d''effet le ', TO_CHAR(dp.date_effet, 'DD/MM/YYYY'),
                              ', application automatique ce jour-là.'),
                       dp.employe_id,
                       CONCAT(CASE WHEN dp.date_effet - ?::date <= 7 THEN 'decision-j7:' ELSE 'decision-j30:' END, dp.id)
                FROM decision_programmee dp
                JOIN employe e ON e.id = dp.employe_id
                CROSS JOIN (""" + SPERS + """
                ) dest
                WHERE dp.statut = 'PROGRAMMEE'
                  AND dp.date_effet > ?::date AND dp.date_effet <= ?::date + 30
                ON CONFLICT (destinataire_id, cle_deduplication) DO NOTHING
                """, aujourdhui, aujourdhui, aujourdhui, aujourdhui);
        int demandes = jdbcTemplate.update("""
                INSERT INTO notification (destinataire_id, type, titre, message, employe_id, cle_deduplication)
                SELECT dest.id, 'DECISION_PROCHE',
                       CASE WHEN d.date_effet - ?::date <= 7 THEN 'Demande : application automatique dans moins d''une semaine'
                            ELSE 'Demande : application automatique dans moins d''un mois' END,
                       CONCAT(d.objet, ' ', d.reference_document,
                              CASE WHEN BTRIM(CONCAT_WS(' ', e.prenom, e.nom)) <> ''
                                   THEN CONCAT(' (', BTRIM(CONCAT_WS(' ', e.prenom, e.nom)), ')') ELSE '' END,
                              ' : acceptée, elle s''appliquera automatiquement le ',
                              TO_CHAR(d.date_effet, 'DD/MM/YYYY'), '.'),
                       d.employe_id,
                       CONCAT(CASE WHEN d.date_effet - ?::date <= 7 THEN 'document-j7:' ELSE 'document-j30:' END, d.id)
                FROM document d
                LEFT JOIN employe e ON e.id = d.employe_id
                CROSS JOIN (""" + SPERS + """
                ) dest
                WHERE d.statut = 'ACCEPTE'
                  AND d.date_effet > ?::date AND d.date_effet <= ?::date + 30
                ON CONFLICT (destinataire_id, cle_deduplication) DO NOTHING
                """, aujourdhui, aujourdhui, aujourdhui, aujourdhui);
        return decisions + demandes;
    }

    private Map<String, Object> lire(Map<String, Object> ligne) {
        Map<String, Object> decision = new HashMap<>(ligne);
        Object texte = ligne.get("donnees");
        try {
            decision.put("donnees", texte == null ? Map.of()
                    : objectMapper.readValue(texte.toString(), new TypeReference<Map<String, Object>>() { }));
        } catch (JacksonException erreur) {
            throw new IllegalStateException("Les données de la décision programmée sont illisibles.", erreur);
        }
        return decision;
    }

    private String json(Map<String, Object> donnees) {
        try {
            return objectMapper.writeValueAsString(donnees == null ? Map.of() : donnees);
        } catch (JacksonException erreur) {
            throw new IllegalArgumentException("Les données de la décision sont invalides.", erreur);
        }
    }
}
