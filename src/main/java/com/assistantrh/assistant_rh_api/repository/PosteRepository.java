        package com.assistantrh.assistant_rh_api.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class PosteRepository {

    private final JdbcTemplate jdbcTemplate;

    public PosteRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Récupère tous les postes avec leur service et leur direction.
     */
    public List<Map<String, Object>> findAll() {

        String sql = """
            SELECT
                p.id,
                p.intitule,
                p.nombre_places,
                p.description,
                s.id AS service_id,
                s.code AS code_service,
                s.nom AS service,
                d.id AS direction_id,
                d.nom AS direction,
                dv.id AS division_id,
                dv.code AS code_division,
                dv.nom AS division,
                r.niveau AS dirige_niveau,
                r.structure AS dirige_structure
            FROM poste p
            JOIN service s
                ON p.service_id = s.id
            LEFT JOIN direction d
                ON s.direction_id = d.id
            LEFT JOIN division dv
                ON dv.id = p.division_id
            LEFT JOIN responsabilite r
                ON r.poste_id = p.id
            ORDER BY p.intitule
            """;

        return jdbcTemplate.queryForList(sql);
    }

    /**
     * Récupère un poste par son identifiant.
     */
    public Map<String, Object> findById(Long id) {

        String sql = """
            SELECT
                p.id,
                p.intitule,
                p.nombre_places,
                p.description,
                s.id AS service_id,
                s.code AS code_service,
                s.nom AS service,
                d.id AS direction_id,
                d.nom AS direction,
                dv.id AS division_id,
                dv.code AS code_division,
                dv.nom AS division,
                r.niveau AS dirige_niveau,
                r.structure AS dirige_structure
            FROM poste p
            JOIN service s
                ON p.service_id = s.id
            LEFT JOIN direction d
                ON s.direction_id = d.id
            LEFT JOIN division dv
                ON dv.id = p.division_id
            LEFT JOIN responsabilite r
                ON r.poste_id = p.id
            WHERE p.id = ?
            """;

        List<Map<String, Object>> results =
                jdbcTemplate.queryForList(sql, id);

        if (results.isEmpty()) {
            return null;
        }

        return results.get(0);
    }

    /**
     * Recherche un poste par son intitulé,
     * sa description, son service ou sa direction.
     */
    public List<Map<String, Object>> search(String query) {

        String recherche = query.trim();

        String sql = """
            SELECT
                p.id,
                p.intitule,
                p.nombre_places,
                p.description,
                s.id AS service_id,
                s.code AS code_service,
                s.nom AS service,
                d.id AS direction_id,
                d.nom AS direction,
                dv.id AS division_id,
                dv.code AS code_division,
                dv.nom AS division,
                r.niveau AS dirige_niveau,
                r.structure AS dirige_structure
            FROM poste p
            JOIN service s
                ON p.service_id = s.id
            LEFT JOIN direction d
                ON s.direction_id = d.id
            LEFT JOIN division dv
                ON dv.id = p.division_id
            LEFT JOIN responsabilite r
                ON r.poste_id = p.id
            WHERE
                p.intitule ILIKE ?
                OR p.description ILIKE ?
                OR s.code ILIKE ?
                OR s.nom ILIKE ?
                OR d.nom ILIKE ?
                OR dv.nom ILIKE ?
            ORDER BY
                CASE
                    WHEN LOWER(p.intitule) = LOWER(?) THEN 1
                    ELSE 2
                END,
                p.intitule,
                s.nom
            """;

        String pattern = "%" + recherche + "%";

        return jdbcTemplate.queryForList(
                sql,
                pattern,
                pattern,
                pattern,
                pattern,
                pattern,
                pattern,
                recherche
        );
    }

    /**
     * Crée un nouveau poste.
     */
    public Map<String, Object> create(
            String intitule,
            String description,
            Long serviceId,
            Long divisionId,
            int nombrePlaces
    ) {
        String sql = """
            INSERT INTO poste (
                intitule,
                description,
                service_id,
                division_id,
                nombre_places
            )
            VALUES (?, ?, ?, ?, ?)
            RETURNING
                id,
                intitule,
                description,
                service_id,
                division_id,
                nombre_places
            """;

        return jdbcTemplate.queryForMap(
                sql,
                intitule,
                description,
                serviceId,
                divisionId,
                nombrePlaces
        );
    }

    /**
     * Modifie un poste existant.
     */
    public Map<String, Object> update(
            Long id,
            String intitule,
            String description,
            Long serviceId,
            Long divisionId,
            int nombrePlaces
    ) {
        String sql = """
            UPDATE poste
            SET
                intitule = ?,
                description = ?,
                service_id = ?,
                division_id = ?,
                nombre_places = ?
            WHERE id = ?
            RETURNING
                id,
                intitule,
                description,
                service_id,
                division_id,
                nombre_places
            """;

        List<Map<String, Object>> results =
                jdbcTemplate.queryForList(
                        sql,
                        intitule,
                        description,
                        serviceId,
                        divisionId,
                        nombrePlaces,
                        id
                );

        if (results.isEmpty()) {
            return null;
        }

        return results.get(0);
    }

    /** Le service d'une division (vide si la division n'existe pas). */
    public Optional<Long> serviceDeLaDivision(Long divisionId) {
        return jdbcTemplate.queryForList("SELECT service_id FROM division WHERE id = ?", Long.class, divisionId)
                .stream().findFirst();
    }

    /** Le nombre d'agents qui occupent ce poste aujourd'hui (affectation en cours). */
    public int occupantsActuels(Long posteId) {
        Integer n = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM affectation WHERE poste_id = ? AND date_fin IS NULL", Integer.class, posteId);
        return n == null ? 0 : n;
    }

    /**
     * Supprime un poste.
     */
    public boolean delete(Long id) {

        String sql = """
            DELETE FROM poste
            WHERE id = ?
            """;

        return jdbcTemplate.update(sql, id) > 0;
    }

    /** Les postes d'un service, d'une direction, ou tous (filtres facultatifs), avec leurs places. */
    public List<Map<String, Object>> postesAvecPlaces(Long serviceId, Long directionId) {
        return jdbcTemplate.queryForList("""
            SELECT p.id, p.intitule, p.description, p.nombre_places,
                   s.id AS service_id, s.code AS code_service, s.nom AS service,
                   d.id AS direction_id, d.nom AS direction,
                   dv.id AS division_id, dv.nom AS division,
                   r.niveau IS NOT NULL AS responsable, r.niveau AS dirige_niveau, r.structure AS dirige_structure
            FROM poste p
            JOIN service s ON s.id = p.service_id
            LEFT JOIN direction d ON d.id = s.direction_id
            LEFT JOIN division dv ON dv.id = p.division_id
            LEFT JOIN responsabilite r ON r.poste_id = p.id
            WHERE (?::bigint IS NULL OR p.service_id = ?)
              AND (?::bigint IS NULL OR s.direction_id = ?)
            ORDER BY d.nom NULLS LAST, s.nom, COALESCE(r.rang, 9), dv.nom NULLS FIRST, p.intitule, p.id
            """, serviceId, serviceId, directionId, directionId);
    }

    /**
     * Le départ annoncé le plus proche du titulaire « e » de l'affectation « a »
     * (colonnes annonce.date_effet, annonce.nature) : demande de retraite ou de
     * mutation vers un autre poste (créée ou acceptée), retraite, départ ou
     * mutation vers un autre poste programmés. Partagé avec le contrôle de place.
     */
    static final String DEPART_ANNONCE = """
            LEFT JOIN LATERAL (
                SELECT depart.date_effet, depart.nature
                FROM (
                    SELECT d.date_effet,
                           CASE t.code WHEN 'RETRAITE' THEN 'DEMANDE_RETRAITE' ELSE 'DEMANDE_MUTATION' END AS nature,
                           CASE t.code WHEN 'RETRAITE' THEN 1 ELSE 4 END AS rang
                    FROM document d
                    JOIN type_document t ON t.id = d.type_document_id
                    WHERE d.employe_id = e.id AND d.statut IN ('CREE', 'ACCEPTE') AND d.date_effet IS NOT NULL
                      AND (t.code = 'RETRAITE'
                           OR (t.code = 'MUTATION'
                               AND (d.donnees -> 'situationDemandee' ->> 'posteId') IS NOT NULL
                               AND (d.donnees -> 'situationDemandee' ->> 'posteId')::int <> a.poste_id))
                    UNION ALL
                    SELECT dp.date_effet,
                           CASE dp.type_code WHEN 'RETRAITE' THEN 'RETRAITE_PROGRAMMEE'
                                WHEN 'DEPART' THEN 'DEPART_PROGRAMME' ELSE 'MUTATION_PROGRAMMEE' END,
                           CASE dp.type_code WHEN 'MUTATION' THEN 3 ELSE 2 END
                    FROM decision_programmee dp
                    WHERE dp.employe_id = e.id AND dp.statut = 'PROGRAMMEE'
                      AND (dp.type_code IN ('RETRAITE', 'DEPART')
                           OR (dp.type_code = 'MUTATION'
                               AND (dp.donnees ->> 'posteId') IS NOT NULL
                               AND (dp.donnees ->> 'posteId')::int <> a.poste_id))
                ) depart
                ORDER BY depart.date_effet, depart.rang
                LIMIT 1
            ) annonce ON TRUE
            """;

    /**
     * Le même départ, mais seulement s'il est décidé (demande acceptée, ou décision
     * programmée) : une demande seulement créée peut encore être refusée, elle ne
     * libère donc pas de place pour un autre agent.
     */
    static final String DEPART_DECIDE = DEPART_ANNONCE.replace(
            "d.statut IN ('CREE', 'ACCEPTE')", "d.statut = 'ACCEPTE'");

    /**
     * Les agents en poste (affectation en cours, pas à la retraite) avec ce qui
     * annonce leur départ du poste : le plus proche entre une demande de retraite
     * ou de mutation vers un autre poste (créée ou acceptée), une retraite, un
     * départ ou une mutation vers un autre poste déjà programmés (depart_annonce,
     * depart_nature) ; et le jour où la durée de service exigée (donnée du type
     * RETRAITE) est atteinte.
     */
    public List<Map<String, Object>> occupants(Long serviceId, Long directionId) {
        return jdbcTemplate.queryForList("""
            SELECT a.poste_id, e.id, e.nom, e.prenom, e.matricule, e.photo,
                   te.nom AS type_emploi, ca.code AS categorie, e.categorie_id,
                   annonce.date_effet AS depart_annonce, annonce.nature AS depart_nature,
                   (SELECT (e.date_embauche + MAKE_INTERVAL(years => t.anciennete_service_min_annees))::date
                    FROM type_document t WHERE t.code = 'RETRAITE') AS retraite_possible,
                   (SELECT MAX(cg.date_fin) FROM conge cg WHERE cg.employe_id = e.id
                      AND CURRENT_DATE BETWEEN cg.date_debut AND cg.date_fin) AS en_conge_jusquau
            FROM affectation a
            JOIN employe e ON e.id = a.employe_id
            JOIN poste p ON p.id = a.poste_id
            JOIN service s ON s.id = p.service_id
            LEFT JOIN type_emploi te ON te.id = e.type_emploi_id
            LEFT JOIN categorie ca ON ca.id = e.categorie_id
            """ + DEPART_ANNONCE + """
            WHERE a.date_fin IS NULL AND agent_en_activite(e.id)
              AND (?::bigint IS NULL OR p.service_id = ?)
              AND (?::bigint IS NULL OR s.direction_id = ?)
            ORDER BY e.nom, e.prenom
            """, serviceId, serviceId, directionId, directionId);
    }

    /**
     * Les agents en activité qui pourraient occuper ce poste (tous, sauf ses titulaires),
     * avec ce qui sert à les conseiller : même service ou direction, ancien passage sur
     * ce poste, catégorie, retraite, autre poste pour lequel ils sont déjà choisis, et
     * si leur départ laisserait leur propre poste sans titulaire.
     * employeId : un seul agent (analyse d'un choix libre), ou null pour tous.
     */
    public List<Map<String, Object>> agentsPourPoste(Long posteId, Integer employeId) {
        return jdbcTemplate.queryForList("""
            WITH cible AS (
                SELECT p.id, p.service_id, p.division_id, s.direction_id,
                       (SELECT MIN(e.categorie_id) FROM affectation a JOIN employe e ON e.id = a.employe_id
                        WHERE a.poste_id = p.id AND a.date_fin IS NULL AND agent_en_activite(e.id)) AS categorie_min
                FROM poste p JOIN service s ON s.id = p.service_id
                WHERE p.id = ?
            )
            SELECT e.id, e.nom, e.prenom, e.matricule, e.photo, te.nom AS type_emploi,
                   ca.code AS categorie, e.categorie_id, po.id AS poste_actuel_id, po.intitule AS poste,
                   s.nom AS service, d.nom AS direction, dva.nom AS division,
                   COALESCE(po.division_id = cible.division_id, FALSE) AS meme_division,
                   COALESCE(s.id = cible.service_id, FALSE) AS meme_service,
                   EXISTS (SELECT 1 FROM responsabilite r WHERE r.poste_id = po.id) AS poste_actuel_responsable,
                   COALESCE(s.direction_id = cible.direction_id, FALSE) AS meme_direction,
                   (SELECT c2.code FROM categorie c2 WHERE c2.id = cible.categorie_min) AS categorie_requise,
                   cible.categorie_min,
                   (SELECT MAX(ad.date_fin) FROM affectation ad
                    WHERE ad.employe_id = e.id AND ad.poste_id = cible.id AND ad.date_fin IS NOT NULL) AS deja_occupe_jusquau,
                   (SELECT MIN(ad.date_debut) FROM affectation ad
                    WHERE ad.employe_id = e.id AND ad.poste_id = cible.id AND ad.date_fin IS NOT NULL) AS deja_occupe_depuis,
                   (SELECT p2.intitule FROM plan_releve pr JOIN poste p2 ON p2.id = pr.poste_id
                    WHERE pr.successeur_id = e.id AND pr.poste_id <> cible.id LIMIT 1) AS deja_choisi_pour,
                   (SELECT CONCAT(p3.intitule, ' le ', TO_CHAR(m.date_effet, 'DD/MM/YYYY'))
                    FROM (SELECT d.date_effet, (d.donnees -> 'situationDemandee' ->> 'posteId')::int AS poste_id
                          FROM document d JOIN type_document t ON t.id = d.type_document_id
                          WHERE t.code = 'MUTATION' AND d.statut IN ('CREE', 'ACCEPTE') AND d.employe_id = e.id
                          UNION ALL
                          SELECT dp.date_effet, (dp.donnees ->> 'posteId')::int
                          FROM decision_programmee dp
                          WHERE dp.type_code = 'MUTATION' AND dp.statut = 'PROGRAMMEE' AND dp.employe_id = e.id) m
                    JOIN poste p3 ON p3.id = m.poste_id
                    WHERE m.poste_id <> cible.id AND m.poste_id IS DISTINCT FROM a.poste_id
                    ORDER BY m.date_effet LIMIT 1) AS mutation_en_cours,
                   (SELECT COUNT(*) FROM affectation ao JOIN employe eo ON eo.id = ao.employe_id
                    WHERE ao.poste_id = po.id AND ao.date_fin IS NULL AND agent_en_activite(eo.id)) AS occupants_poste_actuel,
                   ec.code AS grade_code, e.date_embauche,
                   (SELECT (e.date_embauche + MAKE_INTERVAL(years => t.anciennete_service_min_annees))::date
                    FROM type_document t WHERE t.code = 'RETRAITE') AS retraite_possible,
                   (SELECT gi.indice FROM grille_indiciaire gi
                    WHERE gi.categorie_id = e.categorie_id AND gi.echelon_id = hc.echelon_id) AS indice
            FROM cible
            CROSS JOIN employe e
            LEFT JOIN affectation a ON a.employe_id = e.id AND a.date_fin IS NULL
            LEFT JOIN poste po ON po.id = a.poste_id
            LEFT JOIN division dva ON dva.id = po.division_id
            LEFT JOIN service s ON s.id = a.service_id
            LEFT JOIN direction d ON d.id = s.direction_id
            LEFT JOIN type_emploi te ON te.id = e.type_emploi_id
            LEFT JOIN categorie ca ON ca.id = e.categorie_id
            LEFT JOIN historique_carriere hc ON hc.employe_id = e.id AND hc.date_fin IS NULL
            LEFT JOIN echelon ec ON ec.id = hc.echelon_id
            WHERE agent_en_activite(e.id)
              AND a.poste_id IS DISTINCT FROM cible.id
              AND (?::int IS NULL OR e.id = ?)
              -- La liste ne propose que des candidats possibles : une montée d'un niveau au plus,
              -- et pour un poste de chef, un agent qui peut diriger (ni stagiaire ni contractuel).
              AND (?::int IS NOT NULL OR (niveau_poste(a.poste_id) + 1 >= niveau_poste(cible.id)
                   AND (niveau_poste(cible.id) = 0 OR COALESCE(te.peut_diriger, FALSE))))
            ORDER BY e.id
            """, posteId, employeId, employeId, employeId);
    }

    /** Les titulaires actuels du poste et le jour où chacun pourra partir. */
    public List<Map<String, Object>> titulairesDuPoste(Long posteId) {
        return jdbcTemplate.queryForList("""
            SELECT e.id, annonce.date_effet AS depart_annonce, annonce.nature AS depart_nature,
                   (SELECT (e.date_embauche + MAKE_INTERVAL(years => t.anciennete_service_min_annees))::date
                    FROM type_document t WHERE t.code = 'RETRAITE') AS retraite_possible
            FROM affectation a JOIN employe e ON e.id = a.employe_id
            """ + DEPART_ANNONCE + """
            WHERE a.poste_id = ? AND a.date_fin IS NULL AND agent_en_activite(e.id)
            """, posteId);
    }

    /** Les compétences de ces agents (employe_id, libelle). */
    public List<Map<String, Object>> competences(List<Integer> employeIds) {
        if (employeIds.isEmpty()) {
            return List.of();
        }
        return jdbcTemplate.queryForList("SELECT employe_id, libelle FROM employe_competence WHERE employe_id IN ("
                + String.join(",", java.util.Collections.nCopies(employeIds.size(), "?")) + ")", employeIds.toArray());
    }

    /** Les diplômes de ces agents : domaine et niveau (employe_id, domaine, niveau, ordre). */
    public List<Map<String, Object>> diplomes(List<Integer> employeIds) {
        if (employeIds.isEmpty()) {
            return List.of();
        }
        return jdbcTemplate.queryForList("""
            SELECT ed.employe_id, dom.libelle AS domaine, n.libelle AS niveau, n.ordre_academique AS ordre
            FROM employe_diplome ed
            JOIN niveau_diplome n ON n.id = ed.niveau_id
            LEFT JOIN domaine_etude dom ON dom.id = ed.domaine_id
            WHERE ed.employe_id IN (""" + String.join(",", java.util.Collections.nCopies(employeIds.size(), "?")) + ")",
                employeIds.toArray());
    }

    /** Les formations continues de ces agents (employe_id, intitule, annee). */
    public List<Map<String, Object>> formations(List<Integer> employeIds) {
        if (employeIds.isEmpty()) {
            return List.of();
        }
        return jdbcTemplate.queryForList("SELECT employe_id, intitule, annee FROM employe_formation WHERE employe_id IN ("
                + String.join(",", java.util.Collections.nCopies(employeIds.size(), "?")) + ") ORDER BY annee DESC NULLS LAST",
                employeIds.toArray());
    }
}
