package com.assistantrh.assistant_rh_api.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class AffectationRepository {

    private final JdbcTemplate jdbcTemplate;

    public AffectationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Recupere l'affectation actuellement active d'un agent.
     */
    public Map<String, Object> findActiveByEmployeId(Integer employeId) {

        String sql = """
            SELECT
                a.id,
                a.employe_id,
                a.poste_id,
                p.intitule AS poste,
                a.service_id,
                s.code AS service_code,
                s.nom AS service,
                dv.id AS division_id,
                dv.nom AS division,
                a.date_debut,
                a.date_fin,
                a.reference_acte,
                a.observation
            FROM affectation a
            JOIN poste p
                ON p.id = a.poste_id
            JOIN service s
                ON s.id = a.service_id
            LEFT JOIN division dv
                ON dv.id = p.division_id
            WHERE
                a.employe_id = ?
                AND a.date_fin IS NULL
            ORDER BY a.date_debut DESC, a.id DESC
            LIMIT 1
            """;

        List<Map<String, Object>> results =
                jdbcTemplate.queryForList(sql, employeId);

        if (results.isEmpty()) {
            return null;
        }

        return results.get(0);
    }

    /**
     * Termine l'affectation active a la date indiquee.
     */
    public int fermerAffectation(
            Integer affectationId,
            Date dateFin
    ) {
        String sql = """
            UPDATE affectation
            SET date_fin = ?
            WHERE id = ?
              AND date_fin IS NULL
            """;

        return jdbcTemplate.update(
                sql,
                dateFin,
                affectationId
        );
    }

    /**
     * Pourquoi un agent de ce type d'emploi ne peut pas occuper ce poste de responsable
     * (vide : il le peut). La règle est en base : type_emploi.peut_diriger.
     */
    public Optional<String> empechementDirection(Integer typeEmploiId, Integer posteId) {
        if (typeEmploiId == null || posteId == null) {
            return Optional.empty();
        }
        return jdbcTemplate.queryForList("SELECT empechement_direction(?, ?)", String.class, typeEmploiId, posteId)
                .stream().filter(java.util.Objects::nonNull).findFirst();
    }

    /** Même règle pour un agent existant (son type d'emploi actuel). */
    public Optional<String> empechementDirectionAgent(Integer employeId, Integer posteId) {
        return jdbcTemplate.queryForList(
                "SELECT empechement_direction(e.type_emploi_id, ?) FROM employe e WHERE e.id = ?",
                String.class, posteId, employeId)
                .stream().filter(java.util.Objects::nonNull).findFirst();
    }

    /**
     * Cree une nouvelle affectation.
     */
    public int creer(
            Integer employeId,
            Integer posteId,
            Integer serviceId,
            Date dateDebut,
            String referenceActe,
            String observation
    ) {
        String sql = """
            INSERT INTO affectation (
                employe_id,
                poste_id,
                service_id,
                date_debut,
                date_fin,
                reference_acte,
                observation
            )
            VALUES (?, ?, ?, ?, NULL, ?, ?)
            """;

        return jdbcTemplate.update(
                sql,
                employeId,
                posteId,
                serviceId,
                dateDebut,
                referenceActe,
                observation
        );
    }

    /**
     * Recupere l'historique des affectations d'un agent.
     */
    public List<Map<String, Object>> findByEmployeId(Integer employeId) {

        String sql = """
            SELECT
                a.id,
                a.employe_id,
                a.poste_id,
                p.intitule AS poste,
                a.service_id,
                s.code AS service_code,
                s.nom AS service,
                dv.id AS division_id,
                dv.nom AS division,
                a.date_debut,
                a.date_fin,
                a.reference_acte,
                a.observation
            FROM affectation a
            JOIN poste p
                ON p.id = a.poste_id
            JOIN service s
                ON s.id = a.service_id
            LEFT JOIN division dv
                ON dv.id = p.division_id
            WHERE a.employe_id = ?
            ORDER BY a.date_debut DESC, a.id DESC
            """;

        return jdbcTemplate.queryForList(
                sql,
                employeId
        );
    }

    /**
     * Places et occupants d'un poste, hors de l'agent indiqué (qui le quitterait
     * ou y resterait). Le poste est verrouillé jusqu'à la fin de la transaction :
     * deux affectations simultanées ne peuvent pas prendre la même dernière place.
     */
    public Map<String, Object> occupationPoste(Integer posteId, Integer employeId) {
        return jdbcTemplate.queryForMap("""
            SELECT p.intitule, p.nombre_places AS places,
                   (SELECT COUNT(*) FROM affectation a
                    JOIN employe e ON e.id = a.employe_id
                    WHERE a.poste_id = p.id AND a.date_fin IS NULL
                      AND agent_en_activite(e.id) AND a.employe_id <> ?)::int AS occupes
            FROM poste p
            WHERE p.id = ?
            FOR UPDATE OF p
            """, employeId == null ? 0 : employeId, posteId);
    }

    /**
     * Les titulaires actuels du poste (sauf employeId) : pour chacun, son départ annoncé le plus proche, ou null.
     * Pendant un échange de postes, ceux qui partent dans l'échange ne comptent pas : leur place est libre.
     */
    public List<java.time.LocalDate> departsAnnonces(Integer posteId, Integer employeId) {
        return jdbcTemplate.query("""
            SELECT annonce.date_effet
            FROM affectation a
            JOIN employe e ON e.id = a.employe_id
            """ + PosteRepository.DEPART_ANNONCE + """
            WHERE a.poste_id = ? AND a.date_fin IS NULL
              AND agent_en_activite(e.id) AND a.employe_id <> ?
              AND NOT (a.employe_id = ANY (?))
            """, (rs, i) -> {
                java.sql.Date jour = rs.getDate(1);
                return jour == null ? null : jour.toLocalDate();
            }, posteId, employeId == null ? 0 : employeId, partantsDeLEchange());
    }

    /**
     * Les arrivées déjà décidées vers ce poste : mutation acceptée ou programmée
     * d'un autre agent qui ne l'occupe pas encore, quelle que soit sa date.
     */
    public int arriveesDecidees(Integer posteId, Integer employeId) {
        Integer total = jdbcTemplate.queryForObject("""
            SELECT COUNT(DISTINCT arrivee.employe_id)::int FROM (
                SELECT d.employe_id
                FROM document d
                JOIN type_document t ON t.id = d.type_document_id
                WHERE t.code = 'MUTATION' AND d.statut = 'ACCEPTE'
                  AND (d.donnees -> 'situationDemandee' ->> 'posteId') = CAST(? AS text)
                UNION ALL
                SELECT dp.employe_id
                FROM decision_programmee dp
                WHERE dp.type_code = 'MUTATION' AND dp.statut = 'PROGRAMMEE'
                  AND (dp.donnees ->> 'posteId') = CAST(? AS text)
            ) arrivee
            WHERE arrivee.employe_id <> ? AND agent_en_activite(arrivee.employe_id)
              AND NOT EXISTS (SELECT 1 FROM affectation a
                              WHERE a.employe_id = arrivee.employe_id AND a.poste_id = ? AND a.date_fin IS NULL)
            """, Integer.class, posteId, posteId, employeId == null ? 0 : employeId, posteId);
        return total == null ? 0 : total;
    }

    /**
     * Refuse une affectation sur ce poste à la date d'effet « jour » s'il sera
     * complet ce jour-là. Pour une date à venir, les titulaires dont le départ
     * est annoncé au plus tard ce jour-là libèrent leur place, et les arrivées
     * déjà décidées en prennent une. Aujourd'hui ou avant : l'occupation réelle.
     */
    public void verifierPlaceLibreAu(Integer posteId, Integer employeId, java.time.LocalDate jour) {
        java.time.LocalDate aujourdhui = java.time.LocalDate.now();
        if (jour == null || !jour.isAfter(aujourdhui)) {
            verifierPlaceLibre(posteId, employeId);
            return;
        }
        Map<String, Object> occupation = occupationPoste(posteId, employeId);
        int places = ((Number) occupation.get("places")).intValue();
        List<java.time.LocalDate> departs = departsAnnonces(posteId, employeId);
        long partis = departs.stream().filter(depart -> depart != null && !depart.isAfter(jour)).count();
        int arrivees = arriveesDecidees(posteId, employeId);
        long occupes = departs.size() - partis + arrivees;
        if (occupes < places) {
            return;
        }
        java.time.format.DateTimeFormatter format = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
        java.util.Optional<java.time.LocalDate> prochain = departs.stream()
                .filter(depart -> depart != null && depart.isAfter(jour)).min(java.time.LocalDate::compareTo);
        throw new IllegalArgumentException("Le poste « " + occupation.get("intitule") + " » sera complet le "
                + jour.format(format) + " (" + occupes + "/" + places + ")"
                + (arrivees > 0 ? ", arrivées déjà décidées comprises" : "")
                + (prochain.isPresent() && arrivees == 0
                        ? " : un titulaire part le " + prochain.get().format(format) + ", choisissez cette date ou une date suivante."
                        : " : libérez une place ou augmentez son nombre de places."));
    }

    /**
     * Les agents qui quittent leur poste dans l'échange en cours (mutations croisées
     * appliquées ensemble) : leur place compte comme libre. Vide hors d'un échange.
     */
    private static final ThreadLocal<java.util.Set<Integer>> PARTANTS_DE_L_ECHANGE = new ThreadLocal<>();

    /** Exécute l'action pendant un échange de postes entre ces agents. */
    public void pendantUnEchange(java.util.Set<Integer> partants, Runnable action) {
        PARTANTS_DE_L_ECHANGE.set(java.util.Set.copyOf(partants));
        try {
            action.run();
        } finally {
            PARTANTS_DE_L_ECHANGE.remove();
        }
    }

    /** Refuse une affectation sur un poste dont toutes les places sont prises. */
    public void verifierPlaceLibre(Integer posteId, Integer employeId) {
        Map<String, Object> occupation = occupationPoste(posteId, employeId);
        int places = ((Number) occupation.get("places")).intValue();
        int occupes = ((Number) occupation.get("occupes")).intValue() - partantsDeLEchange(posteId, employeId);
        if (occupes >= places) {
            throw new IllegalArgumentException("Le poste « " + occupation.get("intitule") + " » est complet ("
                    + occupes + "/" + places + ") : libérez une place ou augmentez son nombre de places.");
        }
    }

    private static Integer[] partantsDeLEchange() {
        java.util.Set<Integer> partants = PARTANTS_DE_L_ECHANGE.get();
        return partants == null ? new Integer[0] : partants.toArray(Integer[]::new);
    }

    /** Les titulaires actuels du poste (sauf employeId) qui le quittent dans l'échange en cours. */
    private int partantsDeLEchange(Integer posteId, Integer employeId) {
        java.util.Set<Integer> partants = PARTANTS_DE_L_ECHANGE.get();
        if (partants == null || partants.isEmpty()) {
            return 0;
        }
        Integer nombre = jdbcTemplate.queryForObject("""
            SELECT COUNT(*)::int FROM affectation a
            WHERE a.poste_id = ? AND a.date_fin IS NULL AND a.employe_id <> ?
              AND a.employe_id = ANY (?)
            """, Integer.class, posteId, employeId == null ? 0 : employeId,
                partants.toArray(Integer[]::new));
        return nombre == null ? 0 : nombre;
    }

    /** Après un échange : aucun poste ne doit compter plus de titulaires que de places. */
    public void verifierSansSurnombre(Integer posteId) {
        Map<String, Object> occupation = occupationPoste(posteId, null);
        int places = ((Number) occupation.get("places")).intValue();
        int occupes = ((Number) occupation.get("occupes")).intValue();
        if (occupes > places) {
            throw new IllegalArgumentException("Le poste « " + occupation.get("intitule") + " » compterait "
                    + occupes + " titulaires pour " + places + " place" + (places > 1 ? "s" : "") + ".");
        }
    }
}
