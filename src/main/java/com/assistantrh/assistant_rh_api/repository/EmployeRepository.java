package com.assistantrh.assistant_rh_api.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class EmployeRepository {

    private final JdbcTemplate jdbcTemplate;

    /**
     * Seule définition d'un dossier incomplet (agent aliasé « e ») : il manque
     * une pièce d'identité ou de contact, ou la photo. Les champs manquants,
     * séparés par des virgules (vide : dossier complet).
     */
    public static final String CHAMPS_MANQUANTS = """
            CONCAT_WS(',',
                CASE WHEN NULLIF(BTRIM(e.cin), '') IS NULL THEN 'cin' END,
                CASE WHEN NULLIF(BTRIM(e.telephone), '') IS NULL THEN 'telephone' END,
                CASE WHEN NULLIF(BTRIM(e.adresse), '') IS NULL THEN 'adresse' END,
                CASE WHEN e.date_naissance IS NULL THEN 'date_naissance' END,
                CASE WHEN NULLIF(BTRIM(e.lieu_naissance), '') IS NULL THEN 'lieu_naissance' END,
                CASE WHEN NULLIF(BTRIM(e.photo), '') IS NULL THEN 'photo' END)""";

    public static final String DOSSIER_INCOMPLET = "(" + CHAMPS_MANQUANTS + " <> '')";

    public EmployeRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Liste tous les agents avec leur affectation actuelle.
     */
    public List<Map<String, Object>> findAll() {

        String sql = """
            SELECT
                e.id,
                e.matricule,
                e.nom,
                e.prenom,
                e.date_naissance,
                e.date_embauche,
                e.photo,

                a.poste_id,
                p.intitule AS poste,

                a.service_id,
                s.code AS code_service,
                s.nom AS service,

                d.id AS direction_id,
                d.nom AS direction,

                dv.id AS division_id,
                dv.code AS code_division,
                dv.nom AS division,

                -- Un compte SYGPERS actif : réservé au Service du Personnel, il se ferme si l'agent le quitte.
                EXISTS (SELECT 1 FROM utilisateur cu WHERE cu.id = e.user_id AND cu.statut_compte = 'ACTIF')
                    AS compte_utilisateur,

                -- La situation de carrière en cours : grade et indice (liste des carrières).
                (SELECT ec.code FROM historique_carriere h JOIN echelon ec ON ec.id = h.echelon_id
                 WHERE h.employe_id = e.id AND h.date_fin IS NULL
                 ORDER BY h.date_debut DESC LIMIT 1) AS grade_code,
                (SELECT ec.libelle FROM historique_carriere h JOIN echelon ec ON ec.id = h.echelon_id
                 WHERE h.employe_id = e.id AND h.date_fin IS NULL
                 ORDER BY h.date_debut DESC LIMIT 1) AS grade_libelle,
                (SELECT gi.indice FROM historique_carriere h
                 JOIN grille_indiciaire gi ON gi.echelon_id = h.echelon_id AND gi.categorie_id = h.categorie_id
                 WHERE h.employe_id = e.id AND h.date_fin IS NULL
                 ORDER BY h.date_debut DESC LIMIT 1) AS indice,
                (SELECT h.date_debut FROM historique_carriere h
                 WHERE h.employe_id = e.id AND h.date_fin IS NULL
                 ORDER BY h.date_debut DESC LIMIT 1) AS grade_depuis,
                (SELECT ec.duree_min FROM historique_carriere h JOIN echelon ec ON ec.id = h.echelon_id
                 WHERE h.employe_id = e.id AND h.date_fin IS NULL
                 ORDER BY h.date_debut DESC LIMIT 1) AS grade_duree_min,

                te.nom AS type_emploi,
                te.peut_diriger,
                e.date_retraite,
                (SELECT dp.date_depart FROM depart_agent dp WHERE dp.employe_id = e.id) AS date_depart,
                (SELECT dp.motif FROM depart_agent dp WHERE dp.employe_id = e.id) AS motif_depart,
                (SELECT MAX(cg.date_fin) FROM conge cg WHERE cg.employe_id = e.id
                   AND CURRENT_DATE BETWEEN cg.date_debut AND cg.date_fin) AS en_conge_jusquau,

                NOT """ + DOSSIER_INCOMPLET + """
                 AS dossier_complet

            FROM employe e

            LEFT JOIN type_emploi te
                ON te.id = e.type_emploi_id

            LEFT JOIN LATERAL (
                SELECT
                    af.poste_id,
                    af.service_id,
                    af.date_debut,
                    af.id
                FROM affectation af
                WHERE af.employe_id = e.id
                  AND af.date_fin IS NULL
                ORDER BY af.date_debut DESC, af.id DESC
                LIMIT 1
            ) a ON TRUE

            LEFT JOIN poste p
                ON p.id = a.poste_id

            LEFT JOIN service s
                ON s.id = a.service_id

            LEFT JOIN direction d
                ON d.id = s.direction_id

            LEFT JOIN division dv
                ON dv.id = p.division_id

            ORDER BY e.id
            """;

        return jdbcTemplate.queryForList(sql);
    }

    /**
     * Récupère un agent par son identifiant.
     */
    /**
     * L'âge minimum à l'embauche (donnée du type d'emploi). Sans type précisé :
     * le plus petit âge minimum renseigné ; vide si aucun n'est renseigné.
     */
    public Optional<Integer> ageMinimumEmbauche(Integer typeEmploiId) {
        return jdbcTemplate.queryForList("""
                SELECT MIN(age_minimum_embauche) FROM type_emploi
                WHERE (?::integer IS NULL OR id = ?) AND age_minimum_embauche IS NOT NULL
                """, Integer.class, typeEmploiId, typeEmploiId).stream()
                .filter(java.util.Objects::nonNull).findFirst();
    }

    public Optional<Map<String, Object>> findById(Integer id) {

        String sql = """
            SELECT
                e.id,
                e.user_id,
                -- Un compte SYGPERS actif : réservé au Service du Personnel, il se ferme si l'agent le quitte.
                EXISTS (SELECT 1 FROM utilisateur cu WHERE cu.id = e.user_id AND cu.statut_compte = 'ACTIF')
                    AS compte_utilisateur,
                e.matricule,
                e.nom,
                e.prenom,
                e.sexe,
                e.adresse,
                e.cin,
                e.telephone,
                e.email AS email_agent,
                e.localite_residence_id,
                lr.nom AS localite_residence_nom,
                lr.niveau AS localite_residence_niveau,
                e.date_naissance,
                e.lieu_naissance,
                e.date_embauche,

                e.type_emploi_id,
                te.nom AS type_emploi,
                te.peut_diriger,
                e.date_retraite,
                (SELECT dp.date_depart FROM depart_agent dp WHERE dp.employe_id = e.id) AS date_depart,
                (SELECT dp.motif FROM depart_agent dp WHERE dp.employe_id = e.id) AS motif_depart,
                (SELECT MAX(cg.date_fin) FROM conge cg WHERE cg.employe_id = e.id AND CURRENT_DATE BETWEEN cg.date_debut AND cg.date_fin) AS en_conge_jusquau,
                """ + CHAMPS_MANQUANTS + """
                 AS champs_manquants,

                e.categorie_id,
                c.code AS categorie,
                c.rang AS categorie_rang,

                co.id AS corps_id,
                co.code AS corps,
                co.libelle AS corps_libelle,

                e.photo,

                u.email,

                a.id AS affectation_id,
                a.poste_id,
                p.intitule AS poste,
                p.description AS description_poste,

                a.service_id,
                s.code AS code_service,
                s.nom AS service,
                s.description AS description_service,

                d.id AS direction_id,
                d.nom AS direction,
                dv.id AS division_id,
                dv.code AS code_division,
                dv.nom AS division,
                dv.description AS description_division,

                a.date_debut AS affectation_date_debut,
                a.date_fin AS affectation_date_fin,
                a.reference_acte AS affectation_reference_acte,
                a.observation AS affectation_observation,

                sc.id AS historique_carriere_id,
                ec.classe_id,
                cl.libelle AS classe,
                cl.libelle AS classe_libelle,
                cl.ordre AS classe_ordre,
                sc.echelon_id,
                ec.ordre AS echelon,
                ec.ordre AS echelon_ordre,
                ec.duree_min AS echelon_duree_min,
                ec.code AS grade_code,
                ec.libelle AS grade_libelle,
                (SELECT pa.libelle FROM parcours pa WHERE pa.id = cl.parcours_id) AS parcours_libelle,
                (SELECT gi.indice FROM grille_indiciaire gi
                 WHERE gi.categorie_id = e.categorie_id AND gi.echelon_id = sc.echelon_id) AS indice,
                sc.date_debut AS carriere_date_debut,
                sc.date_fin AS carriere_date_fin

            FROM employe e

            LEFT JOIN localite lr
                ON lr.id = e.localite_residence_id

            LEFT JOIN utilisateur u
                ON u.id = e.user_id

            LEFT JOIN type_emploi te
                ON te.id = e.type_emploi_id

            LEFT JOIN categorie c
                ON c.id = e.categorie_id

            LEFT JOIN corps co
                ON co.id = c.corps_id

            LEFT JOIN LATERAL (
                SELECT
                    af.id,
                    af.poste_id,
                    af.service_id,
                    af.date_debut,
                    af.date_fin,
                    af.reference_acte,
                    af.observation
                FROM affectation af
                WHERE af.employe_id = e.id
                  AND af.date_fin IS NULL
                ORDER BY af.date_debut DESC, af.id DESC
                LIMIT 1
            ) a ON TRUE

            LEFT JOIN poste p
                ON p.id = a.poste_id

            LEFT JOIN service s
                ON s.id = a.service_id

            LEFT JOIN direction d
                ON d.id = s.direction_id


            LEFT JOIN division dv

                ON dv.id = p.division_id

            LEFT JOIN LATERAL (
                SELECT
                    sc2.id,
                    sc2.echelon_id,
                    sc2.date_debut,
                    sc2.date_fin
                FROM historique_carriere sc2
                WHERE sc2.employe_id = e.id
                  AND sc2.date_fin IS NULL
                ORDER BY sc2.date_debut DESC, sc2.id DESC
                LIMIT 1
            ) sc ON TRUE

            LEFT JOIN echelon ec
                ON ec.id = sc.echelon_id

            LEFT JOIN classe cl
                ON cl.id = ec.classe_id

            WHERE e.id = ?
            """;

        List<Map<String, Object>> result =
                jdbcTemplate.queryForList(sql, id);

        if (result.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(result.get(0));
    }

    public boolean verrouillerPourAffectation(Integer id) {
        ResultSetExtractor<Boolean> extractor = resultSet -> resultSet.next();
        return jdbcTemplate.query("""
                SELECT id
                FROM employe
                WHERE id = ?
                FOR UPDATE
                """, extractor, id);
    }

    public int updateCategorie(
            Integer employeId,
            Integer ancienneCategorieId,
            Integer nouvelleCategorieId
    ) {
        // La base aligne déjà la catégorie sur la situation en cours (déclencheur) :
        // trouver la nouvelle catégorie en place n'est pas un conflit. Une troisième
        // valeur, si : quelqu'un d'autre a changé la catégorie entre-temps.
        return jdbcTemplate.update("""
                UPDATE employe
                SET categorie_id = ?
                WHERE id = ?
                  AND (categorie_id IS NOT DISTINCT FROM ?
                       OR categorie_id IS NOT DISTINCT FROM ?)
                """,
                nouvelleCategorieId, employeId, ancienneCategorieId, nouvelleCategorieId
        );
    }

    /**
     * Vérifie si un CIN est déjà utilisé par un autre agent.
     */
    public boolean existsByCinAndIdNot(String cin, Integer employeId) {

        String sql = """
        SELECT COUNT(*)
        FROM employe
        WHERE cin = ?
          AND id <> ?
        """;

        Integer count = jdbcTemplate.queryForObject(
                sql,
                Integer.class,
                cin,
                employeId
        );

        return count != null && count > 0;
    }

    /**
     * Récupère l'agent associé à un utilisateur.
     */
    public Optional<Map<String, Object>> findByUserId(Integer userId) {

        String sql = """
            SELECT
                e.id,
                e.user_id,
                e.matricule,
                e.nom,
                e.prenom,
                e.sexe,
                e.adresse,
                e.cin,
                e.telephone,
                e.email AS email_agent,
                e.localite_residence_id,
                lr.nom AS localite_residence_nom,
                lr.niveau AS localite_residence_niveau,
                e.date_naissance,
                e.lieu_naissance,
                e.date_embauche,

                e.type_emploi_id,
                te.nom AS type_emploi,
                e.date_retraite,
                (SELECT dp.date_depart FROM depart_agent dp WHERE dp.employe_id = e.id) AS date_depart,
                (SELECT dp.motif FROM depart_agent dp WHERE dp.employe_id = e.id) AS motif_depart,
                (SELECT MAX(cg.date_fin) FROM conge cg WHERE cg.employe_id = e.id AND CURRENT_DATE BETWEEN cg.date_debut AND cg.date_fin) AS en_conge_jusquau,

                e.categorie_id,
                c.code AS categorie,

                co.id AS corps_id,
                co.code AS corps,
                co.libelle AS corps_libelle,

                e.photo,

                u.email,

                a.id AS affectation_id,
                a.poste_id,
                p.intitule AS poste,
                a.service_id,
                s.code AS code_service,
                s.nom AS service,

                d.id AS direction_id,
                d.nom AS direction,
                dv.id AS division_id,
                dv.code AS code_division,
                dv.nom AS division,
                dv.description AS description_division,

                a.date_debut AS affectation_date_debut,

                sc.id AS historique_carriere_id,
                ec.classe_id,
                cl.libelle AS classe,
                cl.libelle AS classe_libelle,
                cl.ordre AS classe_ordre,
                sc.echelon_id,
                ec.ordre AS echelon,
                ec.ordre AS echelon_ordre,
                ec.duree_min AS echelon_duree_min,
                sc.date_debut AS carriere_date_debut

            FROM employe e

            LEFT JOIN localite lr
                ON lr.id = e.localite_residence_id

            LEFT JOIN utilisateur u
                ON u.id = e.user_id

            LEFT JOIN type_emploi te
                ON te.id = e.type_emploi_id

            LEFT JOIN categorie c
                ON c.id = e.categorie_id


            LEFT JOIN corps co
                ON co.id = c.corps_id

            LEFT JOIN LATERAL (
                SELECT
                    af.id,
                    af.poste_id,
                    af.service_id,
                    af.date_debut
                FROM affectation af
                WHERE af.employe_id = e.id
                  AND af.date_fin IS NULL
                ORDER BY af.date_debut DESC, af.id DESC
                LIMIT 1
            ) a ON TRUE

            LEFT JOIN poste p
                ON p.id = a.poste_id

            LEFT JOIN service s
                ON s.id = a.service_id

            LEFT JOIN direction d
                ON d.id = s.direction_id


            LEFT JOIN division dv

                ON dv.id = p.division_id

            LEFT JOIN LATERAL (
                SELECT
                    sc2.id,
                    sc2.echelon_id,
                    sc2.date_debut
                FROM historique_carriere sc2
                WHERE sc2.employe_id = e.id
                  AND sc2.date_fin IS NULL
                ORDER BY sc2.date_debut DESC, sc2.id DESC
                LIMIT 1
            ) sc ON TRUE

            LEFT JOIN echelon ec
                ON ec.id = sc.echelon_id

            LEFT JOIN classe cl
                ON cl.id = ec.classe_id

            WHERE e.user_id = ?
            """;

        List<Map<String, Object>> result =
                jdbcTemplate.queryForList(sql, userId);

        if (result.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(result.get(0));
    }

    /**
     * Recherche générale d'agents.
     */
    public List<Map<String, Object>> search(String query) {

        String recherche = query == null ? "" : query.trim();

        if (recherche.isEmpty()) {
            return findAll();
        }

        String sqlServiceExact = """
            SELECT
                e.id,
                e.matricule,
                e.nom,
                e.prenom,
                e.date_naissance,
                e.date_embauche,
                e.photo,

                a.poste_id,
                p.intitule AS poste,

                a.service_id,
                s.code AS code_service,
                s.nom AS service,

                d.id AS direction_id,
                d.nom AS direction,
                dv.id AS division_id,
                dv.code AS code_division,
                dv.nom AS division,
                dv.description AS description_division,

                1.0 AS pertinence

            FROM employe e

            LEFT JOIN LATERAL (
                SELECT
                    af.poste_id,
                    af.service_id,
                    af.date_debut,
                    af.id
                FROM affectation af
                WHERE af.employe_id = e.id
                  AND af.date_fin IS NULL
                ORDER BY af.date_debut DESC, af.id DESC
                LIMIT 1
            ) a ON TRUE

            LEFT JOIN poste p
                ON p.id = a.poste_id

            LEFT JOIN service s
                ON s.id = a.service_id

            LEFT JOIN direction d
                ON d.id = s.direction_id


            LEFT JOIN division dv

                ON dv.id = p.division_id

            WHERE LOWER(s.code) = LOWER(?)

            ORDER BY e.id
            """;

        List<Map<String, Object>> serviceExact =
                jdbcTemplate.queryForList(
                        sqlServiceExact,
                        recherche
                );

        if (!serviceExact.isEmpty()) {
            return serviceExact;
        }

        String sql = """
            SELECT
                e.id,
                e.matricule,
                e.nom,
                e.prenom,
                e.date_naissance,
                e.date_embauche,
                e.photo,

                a.poste_id,
                p.intitule AS poste,

                a.service_id,
                s.code AS code_service,
                s.nom AS service,

                d.id AS direction_id,
                d.nom AS direction,
                dv.id AS division_id,
                dv.code AS code_division,
                dv.nom AS division,
                dv.description AS description_division,

                GREATEST(
                    similarity(lower(e.nom), lower(?)),
                    similarity(lower(e.prenom), lower(?)),
                    similarity(
                        lower(e.prenom || ' ' || e.nom),
                        lower(?)
                    ),
                    similarity(
                        lower(e.nom || ' ' || e.prenom),
                        lower(?)
                    )
                ) AS pertinence

            FROM employe e

            LEFT JOIN LATERAL (
                SELECT
                    af.poste_id,
                    af.service_id,
                    af.date_debut,
                    af.id
                FROM affectation af
                WHERE af.employe_id = e.id
                  AND af.date_fin IS NULL
                ORDER BY af.date_debut DESC, af.id DESC
                LIMIT 1
            ) a ON TRUE

            LEFT JOIN poste p
                ON p.id = a.poste_id

            LEFT JOIN service s
                ON s.id = a.service_id

            LEFT JOIN direction d
                ON d.id = s.direction_id


            LEFT JOIN division dv

                ON dv.id = p.division_id

            WHERE
                e.nom ILIKE ?
                OR e.prenom ILIKE ?
                OR e.matricule ILIKE ?
                OR CONCAT(e.prenom, ' ', e.nom) ILIKE ?
                OR CONCAT(e.nom, ' ', e.prenom) ILIKE ?
                OR p.intitule ILIKE ?
                OR s.code ILIKE ?
                OR s.nom ILIKE ?
                OR d.nom ILIKE ?

                OR similarity(lower(e.nom), lower(?)) >= 0.30
                OR similarity(lower(e.prenom), lower(?)) >= 0.30
                OR similarity(
                    lower(e.prenom || ' ' || e.nom),
                    lower(?)
                ) >= 0.30
                OR similarity(
                    lower(e.nom || ' ' || e.prenom),
                    lower(?)
                ) >= 0.30

            ORDER BY
                pertinence DESC,
                e.id
            """;

        String pattern = "%" + recherche + "%";

        return jdbcTemplate.queryForList(
                sql,
                recherche,
                recherche,
                recherche,
                recherche,

                pattern,
                pattern,
                pattern,
                pattern,
                pattern,
                pattern,
                pattern,
                pattern,
                pattern,

                recherche,
                recherche,
                recherche,
                recherche
        );
    }

    /**
     * Agents dont l'identité correspond exactement à la requête : matricule,
     * ou nom complet dans un ordre ou l'autre (casse et espaces ignorés).
     * Aucune correspondance partielle : la recherche d'agents sert à cela.
     * Plusieurs lignes signalent des homonymes ; l'appelant ne doit pas
     * en choisir une arbitrairement.
     */
    public List<Map<String, Object>> findExactProfileMatches(String query) {

        String recherche = query == null
                ? ""
                : query.trim().replaceAll("\\s+", " ");

        if (recherche.isEmpty()) {
            return List.of();
        }

        String sql = """
            SELECT
                e.id,
                e.matricule,
                e.nom,
                e.prenom,
                e.date_naissance,
                e.date_embauche,
                e.photo,

                a.poste_id,
                p.intitule AS poste,
                p.description AS description_poste,

                a.service_id,
                s.code AS code_service,
                s.nom AS service,
                s.description AS description_service,

                d.id AS direction_id,
                d.nom AS direction,
                dv.id AS division_id,
                dv.code AS code_division,
                dv.nom AS division,
                dv.description AS description_division

            FROM employe e

            LEFT JOIN LATERAL (
                SELECT
                    af.poste_id,
                    af.service_id,
                    af.date_debut,
                    af.id
                FROM affectation af
                WHERE af.employe_id = e.id
                  AND af.date_fin IS NULL
                ORDER BY af.date_debut DESC, af.id DESC
                LIMIT 1
            ) a ON TRUE

            LEFT JOIN poste p
                ON p.id = a.poste_id

            LEFT JOIN service s
                ON s.id = a.service_id

            LEFT JOIN direction d
                ON d.id = s.direction_id


            LEFT JOIN division dv

                ON dv.id = p.division_id

            WHERE
                LOWER(e.matricule) = LOWER(?)
                OR LOWER(CONCAT_WS(' ', e.prenom, e.nom)) = LOWER(?)
                OR LOWER(CONCAT_WS(' ', e.nom, e.prenom)) = LOWER(?)

            ORDER BY e.id

            LIMIT 6
            """;

        return jdbcTemplate.queryForList(sql, recherche, recherche, recherche);
    }

    /**
     * Recherche par matricule.
     * Important pour l'inscription utilisateur.
     */
    public Optional<Map<String, Object>> findByMatricule(
            String matricule
    ) {

        if (matricule == null || matricule.isBlank()) {
            return Optional.empty();
        }

        String sql = """
            SELECT
                e.id,
                e.user_id,
                e.matricule,
                e.nom,
                e.prenom,

                a.service_id

            FROM employe e

            LEFT JOIN LATERAL (
                SELECT
                    af.service_id,
                    af.date_debut,
                    af.id
                FROM affectation af
                WHERE af.employe_id = e.id
                  AND af.date_fin IS NULL
                ORDER BY af.date_debut DESC, af.id DESC
                LIMIT 1
            ) a ON TRUE

            WHERE LOWER(e.matricule) = LOWER(?)
            """;

        List<Map<String, Object>> result =
                jdbcTemplate.queryForList(
                        sql,
                        matricule.trim()
                );

        if (result.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(result.get(0));
    }

    /**
     * Associe un utilisateur à un agent.
     */
    public boolean associerUtilisateur(
            Integer employeId,
            Integer userId
    ) {

        String sql = """
            UPDATE employe
            SET user_id = ?
            WHERE id = ?
              AND user_id IS NULL
            """;

        int lignesModifiees =
                jdbcTemplate.update(
                        sql,
                        userId,
                        employeId
                );

        return lignesModifiees > 0;
    }

    /**
     * Crée un agent.
     *
     * Le poste et le service ne sont PAS enregistrés ici :
     * ils seront enregistrés dans affectation.
     */
    public Integer create(
            String matricule,
            String nom,
            String prenom,
            String sexe,
            String adresse,
            String cin,
            String telephone,
            java.sql.Date dateNaissance,
            String lieuNaissance,
            java.sql.Date dateEmbauche,
            Integer typeEmploiId,
            Integer categorieId,
            String photo,
            Integer userId,
            Long localiteResidenceId
    ) {

        String sql = """
            INSERT INTO employe (
                matricule,
                nom,
                prenom,
                sexe,
                adresse,
                cin,
                telephone,
                date_naissance,
                lieu_naissance,
                date_embauche,
                type_emploi_id,
                categorie_id,
                photo,
                user_id,
                localite_residence_id
            )
            VALUES (
                ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                ?, ?, ?, ?, ?
            )
            RETURNING id
            """;

        return jdbcTemplate.queryForObject(
                sql,
                Integer.class,
                matricule,
                nom,
                prenom,
                sexe,
                adresse,
                cin,
                telephone,
                dateNaissance,
                lieuNaissance,
                dateEmbauche,
                typeEmploiId,
                categorieId,
                photo,
                userId,
                localiteResidenceId
        );
    }

    /**
     * Modifie uniquement les informations personnelles de l'agent.
     */
    public int update(
            Integer employeId,
            String nom,
            String prenom,
            String sexe,
            String adresse,
            String cin,
            String telephone,
            java.sql.Date dateNaissance,
            String lieuNaissance,
            Long localiteResidenceId,
            boolean effacerLocaliteResidence
    ) {

        String sql = """
            UPDATE employe
            SET
                nom = ?,
                prenom = ?,
                sexe = ?,
                adresse = ?,
                cin = ?,
                telephone = ?,
                date_naissance = COALESCE(?, date_naissance),
                lieu_naissance = ?,
                localite_residence_id = CASE
                    WHEN ? THEN NULL
                    ELSE COALESCE(?, localite_residence_id)
                END
            WHERE id = ?
            """;

        return jdbcTemplate.update(
                sql,
                nom,
                prenom,
                sexe,
                adresse,
                cin,
                telephone,
                dateNaissance,
                lieuNaissance,
                effacerLocaliteResidence,
                localiteResidenceId,
                employeId
        );
    }

    /**
     * Met à jour la photo.
     */
    public int updatePhoto(
            Integer id,
            String photo
    ) {

        String sql = """
            UPDATE employe
            SET photo = ?
            WHERE id = ?
            """;

        return jdbcTemplate.update(
                sql,
                photo,
                id
        );
    }

    /**
     * Profil détaillé de l'utilisateur connecté.
     */
    public Optional<Map<String, Object>> findProfilByUserId(
            Integer userId
    ) {

        String sql = """
            SELECT
                e.id,
                e.user_id,
                e.matricule,
                e.nom,
                e.prenom,
                e.sexe,
                e.adresse,
                e.cin,
                e.telephone,
                e.email AS email_agent,
                e.localite_residence_id,
                lr.nom AS localite_residence_nom,
                lr.niveau AS localite_residence_niveau,
                e.date_naissance,
                e.lieu_naissance,
                e.date_embauche,

                e.type_emploi_id,
                te.nom AS type_emploi,
                e.date_retraite,
                (SELECT dp.date_depart FROM depart_agent dp WHERE dp.employe_id = e.id) AS date_depart,
                (SELECT dp.motif FROM depart_agent dp WHERE dp.employe_id = e.id) AS motif_depart,
                (SELECT MAX(cg.date_fin) FROM conge cg WHERE cg.employe_id = e.id AND CURRENT_DATE BETWEEN cg.date_debut AND cg.date_fin) AS en_conge_jusquau,

                e.categorie_id,
                c.code AS categorie,


                co.id AS corps_id,
                co.code AS code_corps,
                co.libelle AS corps,

                a.poste_id,
                p.intitule AS poste,
                p.description AS description_poste,

                a.service_id,
                s.code AS code_service,
                s.nom AS service,
                s.description AS description_service,

                d.id AS direction_id,
                d.nom AS direction,
                dv.id AS division_id,
                dv.code AS code_division,
                dv.nom AS division,
                dv.description AS description_division,

                a.date_debut AS affectation_date_debut,
                a.reference_acte AS affectation_reference_acte,
                a.observation AS affectation_observation,

                sc.id AS historique_carriere_id,
                ec.classe_id,
                cl.libelle AS classe,
                cl.libelle AS classe_libelle,
                cl.ordre AS classe_ordre,
                sc.echelon_id,
                ec.ordre AS echelon,
                ec.ordre AS echelon_ordre,
                ec.duree_min AS echelon_duree_min,
                ec.code AS grade_code,
                ec.libelle AS grade_libelle,
                (SELECT pa.libelle FROM parcours pa WHERE pa.id = cl.parcours_id) AS parcours_libelle,
                (SELECT gi.indice FROM grille_indiciaire gi
                 WHERE gi.categorie_id = e.categorie_id AND gi.echelon_id = sc.echelon_id) AS indice,
                sc.date_debut AS carriere_date_debut,

                e.photo,
                u.email

            FROM employe e

            LEFT JOIN localite lr
                ON lr.id = e.localite_residence_id

            LEFT JOIN utilisateur u
                ON u.id = e.user_id

            LEFT JOIN type_emploi te
                ON te.id = e.type_emploi_id

            LEFT JOIN categorie c
                ON c.id = e.categorie_id


            LEFT JOIN corps co
                ON co.id = c.corps_id

            LEFT JOIN LATERAL (
                SELECT
                    af.id,
                    af.poste_id,
                    af.service_id,
                    af.date_debut,
                    af.date_fin,
                    af.reference_acte,
                    af.observation
                FROM affectation af
                WHERE af.employe_id = e.id
                  AND af.date_fin IS NULL
                ORDER BY af.date_debut DESC, af.id DESC
                LIMIT 1
            ) a ON TRUE

            LEFT JOIN poste p
                ON p.id = a.poste_id

            LEFT JOIN service s
                ON s.id = a.service_id

            LEFT JOIN direction d
                ON d.id = s.direction_id


            LEFT JOIN division dv

                ON dv.id = p.division_id

            LEFT JOIN LATERAL (
                SELECT
                    sc2.id,
                    sc2.echelon_id,
                    sc2.date_debut,
                    sc2.date_fin
                FROM historique_carriere sc2
                WHERE sc2.employe_id = e.id
                  AND sc2.date_fin IS NULL
                ORDER BY sc2.date_debut DESC, sc2.id DESC
                LIMIT 1
            ) sc ON TRUE

            LEFT JOIN echelon ec
                ON ec.id = sc.echelon_id

            LEFT JOIN classe cl
                ON cl.id = ec.classe_id

            WHERE e.user_id = ?
            """;

        List<Map<String, Object>> result =
                jdbcTemplate.queryForList(sql, userId);

        if (result.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(result.get(0));
    }

    /** L'adresse e-mail de l'agent (null l'efface). */
    public int updateEmail(Integer employeId, String email) {
        return jdbcTemplate.update("UPDATE employe SET email = ? WHERE id = ?", email, employeId);
    }

    /** Le matricule de l'agent (autre que employeId) qui a déjà cette adresse, s'il y en a un. */
    public Optional<String> agentAvecEmail(String email, Integer employeId) {
        return jdbcTemplate.queryForList("""
                SELECT matricule FROM employe
                WHERE LOWER(email) = LOWER(?) AND id <> COALESCE(CAST(? AS INTEGER), -1)
                LIMIT 1
                """, String.class, email, employeId).stream().findFirst();
    }
}
