package com.assistantrh.assistant_rh_api.repository;

import com.assistantrh.assistant_rh_api.model.Document;
import com.assistantrh.assistant_rh_api.model.TypeDocument;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Date;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Repository
public class DocumentRhRepository {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public DocumentRhRepository(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    public List<TypeDocument> findAllActiveTypes(LocalDate dateReference) {
        Objects.requireNonNull(
                dateReference,
                "La date de référence est obligatoire."
        );

        String sql = """
            SELECT
                td.id,
                td.code,
                td.libelle,
                td.description,
                td.date_debut_validite,
                td.date_fin_validite,
                td.destinataire_poste_id,
                %1$s AS destinataire_fonction,
                %2$s AS destinataire_titulaire
            FROM type_document td
            LEFT JOIN poste p ON p.id = td.destinataire_poste_id
            LEFT JOIN service s ON s.id = p.service_id
            LEFT JOIN direction di ON di.id = s.direction_id
            WHERE (td.date_debut_validite IS NULL OR td.date_debut_validite <= ?)
              AND (td.date_fin_validite IS NULL OR td.date_fin_validite >= ?)
            ORDER BY td.libelle, td.id
            """.formatted(FONCTION_POSTE, TITULAIRE_POSTE);

        return jdbcTemplate.query(
                sql,
                typeDocumentRowMapper(),
                dateReference,
                dateReference
        );
    }

    /** L'identifiant du type de document de ce code, s'il existe. */
    /**
     * Les partenaires d'échange de cette demande de mutation : les agents qui occupent le
     * poste qu'elle vise et dont une demande de mutation, créée ou acceptée, vise le poste
     * que quitte l'agent. Vide hors d'un échange de postes.
     */
    public java.util.Set<Integer> partenairesDEchange(Long documentId) {
        return new java.util.HashSet<>(jdbcTemplate.queryForList("""
            SELECT DISTINCT autre.employe_id
            FROM document d
            JOIN affectation ici ON ici.employe_id = d.employe_id AND ici.date_fin IS NULL
            JOIN document autre ON autre.id <> d.id AND autre.employe_id <> d.employe_id
            JOIN type_document ta ON ta.id = autre.type_document_id AND ta.code = 'MUTATION'
            JOIN affectation la ON la.employe_id = autre.employe_id AND la.date_fin IS NULL
            WHERE d.id = ? AND autre.statut IN ('CREE', 'ACCEPTE')
              AND CAST(la.poste_id AS text) = (d.donnees -> 'situationDemandee' ->> 'posteId')
              AND (autre.donnees -> 'situationDemandee' ->> 'posteId') = CAST(ici.poste_id AS text)
            """, Integer.class, documentId));
    }

    public Optional<Integer> idTypeDocument(String code) {
        return jdbcTemplate.queryForList("SELECT id FROM type_document WHERE code = ?", Integer.class, code)
                .stream().findFirst();
    }

    public Optional<TypeDocument> findTypeDocumentById(Integer id) {
        String sql = """
            SELECT
                td.id,
                td.code,
                td.libelle,
                td.description,
                td.date_debut_validite,
                td.date_fin_validite,
                td.destinataire_poste_id,
                %1$s AS destinataire_fonction,
                %2$s AS destinataire_titulaire
            FROM type_document td
            LEFT JOIN poste p ON p.id = td.destinataire_poste_id
            LEFT JOIN service s ON s.id = p.service_id
            LEFT JOIN direction di ON di.id = s.direction_id
            WHERE td.id = ?
            """.formatted(FONCTION_POSTE, TITULAIRE_POSTE);

        try {
            return Optional.ofNullable(
                    jdbcTemplate.queryForObject(
                            sql,
                            typeDocumentRowMapper(),
                            id
                    )
            );
        } catch (EmptyResultDataAccessException exception) {
            return Optional.empty();
        }
    }

    public Optional<Map<String, Object>> findMutationDirection(Long id) {
        return findMutationReference(
                """
                SELECT id, nom
                FROM direction
                WHERE id = ?
                """,
                id
        );
    }

    public Optional<Map<String, Object>> findMutationService(Long id) {
        return findMutationReference(
                """
                SELECT
                    s.id,
                    s.nom,
                    s.direction_id,
                    d.nom AS direction
                FROM service s
                LEFT JOIN direction d ON d.id = s.direction_id
                WHERE s.id = ?
                """,
                id
        );
    }

    public Optional<Map<String, Object>> findMutationPoste(Long id) {
        return findMutationReference(
                """
                SELECT
                    p.id,
                    p.intitule,
                    s.id AS service_id,
                    s.nom AS service,
                    s.direction_id,
                    d.nom AS direction,
                    dv.id AS division_id,
                    dv.nom AS division
                FROM poste p
                JOIN service s ON s.id = p.service_id
                LEFT JOIN direction d ON d.id = s.direction_id
                LEFT JOIN division dv ON dv.id = p.division_id
                WHERE p.id = ?
                """,
                id
        );
    }

    private Optional<Map<String, Object>> findMutationReference(
            String sql,
            Long id
    ) {
        List<Map<String, Object>> results = jdbcTemplate.queryForList(sql, id);
        return results.stream().findFirst();
    }

    public List<Document> findDocuments(
            Integer employeId,
            Integer typeDocumentId
    ) {
        String sql = """
            SELECT
                id,
                reference_document,
                type_document_id,
                employe_id,
                destinataire,
                objet,
                date_document,
                date_effet,
                statut,
                fichier_path,
                observation,
                date_creation,
                donnees::text AS donnees,
                auteur_id,
                decision_acceptee,
                decision_signataire,
                decision_date,
                decision_motif,
                decision_saisie_par,
                decision_saisie_le,
                (SELECT COALESCE(NULLIF(BTRIM(CONCAT_WS(' ', es.prenom, es.nom)), ''), us.email)
                 FROM utilisateur us LEFT JOIN employe es ON es.user_id = us.id
                 WHERE us.id = document.decision_saisie_par) AS decision_saisie_par_nom,
                archive_le,
                archive_par,
                (SELECT COALESCE(NULLIF(BTRIM(CONCAT_WS(' ', ea.prenom, ea.nom)), ''), ua.email)
                 FROM utilisateur ua LEFT JOIN employe ea ON ea.user_id = ua.id
                 WHERE ua.id = document.archive_par) AS archive_par_nom
            FROM document
            WHERE (?::integer IS NULL OR employe_id = ?)
              AND (?::integer IS NULL OR type_document_id = ?)
            ORDER BY date_creation DESC, id DESC
            """;

        return jdbcTemplate.query(
                sql,
                documentRowMapper(),
                employeId,
                employeId,
                typeDocumentId,
                typeDocumentId
        );
    }

    public Optional<Document> findDocumentById(Integer id) {
        String sql = """
            SELECT
                id,
                reference_document,
                type_document_id,
                employe_id,
                destinataire,
                objet,
                date_document,
                date_effet,
                statut,
                fichier_path,
                observation,
                date_creation,
                donnees::text AS donnees,
                auteur_id,
                decision_acceptee,
                decision_signataire,
                decision_date,
                decision_motif,
                decision_saisie_par,
                decision_saisie_le,
                (SELECT COALESCE(NULLIF(BTRIM(CONCAT_WS(' ', es.prenom, es.nom)), ''), us.email)
                 FROM utilisateur us LEFT JOIN employe es ON es.user_id = us.id
                 WHERE us.id = document.decision_saisie_par) AS decision_saisie_par_nom,
                archive_le,
                archive_par,
                (SELECT COALESCE(NULLIF(BTRIM(CONCAT_WS(' ', ea.prenom, ea.nom)), ''), ua.email)
                 FROM utilisateur ua LEFT JOIN employe ea ON ea.user_id = ua.id
                 WHERE ua.id = document.archive_par) AS archive_par_nom
            FROM document
            WHERE id = ?
            """;

        return jdbcTemplate.query(
                sql,
                documentRowMapper(),
                id
        ).stream().findFirst();
    }

    /** Le compte qui a créé le document : lui seul pourra le valider. */
    public void enregistrerAuteur(Integer documentId, Integer auteurId) {
        jdbcTemplate.update("UPDATE document SET auteur_id = ? WHERE id = ?", auteurId, documentId);
    }

    /** Ce qu'il faut savoir d'un document pour faire évoluer son statut. */
    public Optional<Map<String, Object>> trouverPourCycle(Long id) {
        return jdbcTemplate.queryForList("""
                SELECT d.id, d.statut, d.auteur_id, d.employe_id, d.reference_document, d.objet,
                       d.date_effet, d.date_document, d.donnees::text AS donnees, td.code AS type_code,
                       d.decision_signataire, d.archive_le
                FROM document d
                JOIN type_document td ON td.id = d.type_document_id
                WHERE d.id = ?
                """, id).stream().findFirst().map(ligne -> {
                    Map<String, Object> document = new java.util.HashMap<>(ligne);
                    Object texte = ligne.get("donnees");
                    try {
                        document.put("donnees", texte == null ? Map.of()
                                : objectMapper.readValue(texte.toString(),
                                        new TypeReference<Map<String, Object>>() { }));
                    } catch (JacksonException erreur) {
                        throw new IllegalStateException("Les données de la demande sont illisibles.", erreur);
                    }
                    return document;
                });
    }

    /**
     * Enregistre la réponse reçue sur papier et passe la demande, encore créée,
     * au statut ACCEPTE ou REFUSE. Une date d'effet accordée remplace la date demandée.
     */
    public boolean enregistrerDecision(
            Long id, String statut, String signataire, LocalDate date,
            String motif, LocalDate dateEffet, Integer saisiePar
    ) {
        return jdbcTemplate.update("""
                UPDATE document
                SET statut = ?, decision_acceptee = (? = 'ACCEPTE'), decision_signataire = ?, decision_date = ?,
                    decision_motif = ?, decision_saisie_par = ?, decision_saisie_le = now(),
                    date_effet = COALESCE(?, date_effet)
                WHERE id = ? AND statut = 'CREE'
                """, statut, statut, signataire, Date.valueOf(date), motif, saisiePar,
                dateEffet == null ? null : Date.valueOf(dateEffet), id) == 1;
    }

    /**
     * Passe le document au statut vers, seulement s'il est dans l'un des
     * statuts depuis : deux actions simultanées ne peuvent pas réussir toutes deux.
     */
    public boolean changerStatut(Long id, String vers, List<String> depuis) {
        String places = String.join(", ", java.util.Collections.nCopies(depuis.size(), "?"));
        List<Object> arguments = new java.util.ArrayList<>();
        arguments.add(vers);
        arguments.add(id);
        arguments.addAll(depuis);
        return jdbcTemplate.update(
                "UPDATE document SET statut = ? WHERE id = ? AND statut IN (" + places + ")",
                arguments.toArray()
        ) == 1;
    }

    /**
     * Range aux archives une demande terminée (appliquée, refusée ou annulée) qui
     * ne l'est pas encore. Son statut ne change pas : il garde l'issue de la demande.
     */
    public boolean archiver(Long id, Integer acteurId) {
        return jdbcTemplate.update("""
                UPDATE document SET archive_le = now(), archive_par = ?
                WHERE id = ? AND archive_le IS NULL AND statut IN ('APPLIQUE', 'REFUSE', 'ANNULE')
                """, acteurId, id) == 1;
    }

    /** Ressort un document des archives : il retrouve sa place parmi les documents. */
    public boolean desarchiver(Long id) {
        return jdbcTemplate.update(
                "UPDATE document SET archive_le = NULL, archive_par = NULL WHERE id = ? AND archive_le IS NOT NULL",
                id) == 1;
    }

    /**
     * Annule la demande si elle est dans l'un des statuts depuis, et garde dans
     * ses données le motif, le jour et l'auteur de l'annulation.
     */
    public boolean annuler(Long id, String motif, Integer acteurId, List<String> depuis) {
        String places = String.join(", ", java.util.Collections.nCopies(depuis.size(), "?"));
        List<Object> arguments = new java.util.ArrayList<>();
        arguments.add(motif);
        arguments.add(acteurId);
        arguments.add(id);
        arguments.addAll(depuis);
        return jdbcTemplate.update("""
                UPDATE document
                SET statut = 'ANNULE',
                    donnees = COALESCE(donnees, '{}'::jsonb) || jsonb_build_object('annulation',
                        jsonb_build_object('motif', CAST(? AS TEXT), 'date', CURRENT_DATE, 'par', CAST(? AS INTEGER)))
                WHERE id = ? AND statut IN (""" + places + ")",
                arguments.toArray()
        ) == 1;
    }

    public Document insertDocument(Document document) {
        String sql = """
            INSERT INTO document (
                reference_document,
                type_document_id,
                employe_id,
                destinataire,
                objet,
                date_document,
                date_effet,
                statut,
                fichier_path,
                observation,
                donnees
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
            RETURNING id
            """;

        String donneesJson;
        try {
            donneesJson = objectMapper.writeValueAsString(document.donnees());
        } catch (JacksonException exception) {
            throw new IllegalStateException(
                    "Impossible de convertir les données du document en JSON.",
                    exception
            );
        }

        Integer id = jdbcTemplate.queryForObject(
                sql,
                Integer.class,
                document.referenceDocument(),
                document.typeDocumentId(),
                document.employeId(),
                document.destinataire(),
                document.objet(),
                document.dateDocument() == null
                        ? null
                        : Date.valueOf(document.dateDocument()),
                document.dateEffet() == null
                        ? null
                        : Date.valueOf(document.dateEffet()),
                document.statut(),
                document.fichierPath(),
                document.observation(),
                donneesJson
        );

        return findDocumentById(id).orElseThrow(
                () -> new IllegalStateException(
                        "Le document inséré n'a pas pu être relu."
                )
        );
    }

    public int updatePdfPath(Integer id, String fichierPath) {
        return jdbcTemplate.update(
                """
                UPDATE document
                SET fichier_path = ?
                WHERE id = ?
                """,
                fichierPath,
                id
        );
    }

    public List<Map<String, Object>> findAll() {

        String sql = """
            SELECT
                d.id,
                d.reference_document,
                d.objet,
                d.date_document,
                d.date_effet,
                d.statut,
                (d.statut = 'ACCEPTE' AND d.date_effet <= CURRENT_DATE) AS applicable,
                d.archive_le,
                d.decision_acceptee,
                d.decision_signataire,
                d.decision_date,
                d.decision_motif,
                d.fichier_path,
                d.observation,

                d.type_document_id,
                td.code AS type_document_code,
                td.libelle AS type_document,

                d.employe_id,
                e.matricule AS agent_matricule,
                e.nom AS agent_nom,
                e.prenom AS agent_prenom,

                a.poste_id,
                p.intitule AS poste,

                a.service_id,
                s.code AS code_service,
                s.nom AS service,

                dir.id AS direction_id,
                dir.nom AS direction

            FROM document d

            LEFT JOIN type_document td
                ON td.id = d.type_document_id

            LEFT JOIN employe e
                ON e.id = d.employe_id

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

            LEFT JOIN direction dir
                ON dir.id = s.direction_id

            ORDER BY d.date_document DESC NULLS LAST, d.id DESC
            """;

        return jdbcTemplate.queryForList(sql);
    }

    public Optional<Map<String, Object>> findById(Long id) {

        String sql = """
            SELECT
                d.id,
                d.reference_document,
                d.objet,
                d.date_document,
                d.date_effet,
                d.statut,
                (d.statut = 'ACCEPTE' AND d.date_effet <= CURRENT_DATE) AS applicable,
                d.archive_le,
                d.decision_acceptee,
                d.decision_signataire,
                d.decision_date,
                d.decision_motif,
                d.fichier_path,
                d.observation,

                d.type_document_id,
                td.code AS type_document_code,
                td.libelle AS type_document,
                td.description AS type_document_description,

                d.employe_id,
                e.matricule AS agent_matricule,
                e.nom AS agent_nom,
                e.prenom AS agent_prenom,

                a.poste_id,
                p.intitule AS poste,

                a.service_id,
                s.code AS code_service,
                s.nom AS service,

                dir.id AS direction_id,
                dir.nom AS direction

            FROM document d

            LEFT JOIN type_document td
                ON td.id = d.type_document_id

            LEFT JOIN employe e
                ON e.id = d.employe_id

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

            LEFT JOIN direction dir
                ON dir.id = s.direction_id

            WHERE d.id = ?
            """;

        List<Map<String, Object>> result =
                jdbcTemplate.queryForList(sql, id);

        if (result.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(result.get(0));
    }

    public List<Map<String, Object>> search(String query) {

        String recherche =
                query == null ? "" : query.trim();

        if (recherche.isEmpty()) {
            return findAll();
        }

        String pattern = "%" + recherche + "%";

        String sql = """
            SELECT
                d.id,
                d.reference_document,
                d.objet,
                d.date_document,
                d.date_effet,
                d.statut,
                (d.statut = 'ACCEPTE' AND d.date_effet <= CURRENT_DATE) AS applicable,
                d.archive_le,
                d.decision_acceptee,
                d.decision_signataire,
                d.decision_date,
                d.decision_motif,
                d.fichier_path,
                d.observation,

                d.type_document_id,
                td.code AS type_document_code,
                td.libelle AS type_document,

                d.employe_id,
                e.matricule AS agent_matricule,
                e.nom AS agent_nom,
                e.prenom AS agent_prenom,

                a.poste_id,
                p.intitule AS poste,

                a.service_id,
                s.code AS code_service,
                s.nom AS service,
                dv.nom AS division,

                dir.id AS direction_id,
                dir.nom AS direction

            FROM document d

            LEFT JOIN type_document td
                ON td.id = d.type_document_id

            LEFT JOIN employe e
                ON e.id = d.employe_id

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

            LEFT JOIN direction dir
                ON dir.id = s.direction_id

            LEFT JOIN division dv
                ON dv.id = p.division_id

            WHERE
                d.reference_document ILIKE ?
                OR d.objet ILIKE ?
                OR d.statut ILIKE ?
                OR td.code ILIKE ?
                OR td.libelle ILIKE ?

                OR e.matricule ILIKE ?
                OR e.nom ILIKE ?
                OR e.prenom ILIKE ?
                OR CONCAT(e.prenom, ' ', e.nom) ILIKE ?
                OR CONCAT(e.nom, ' ', e.prenom) ILIKE ?

                OR p.intitule ILIKE ?
                OR s.code ILIKE ?
                OR s.nom ILIKE ?
                OR dv.nom ILIKE ?
                OR dir.nom ILIKE ?

            ORDER BY
                d.date_document DESC NULLS LAST,
                d.id DESC
            """;

        // Le même motif pour chaque critère : autant de valeurs que de « ? ».
        Object[] motifs = java.util.Collections.nCopies(
                (int) sql.chars().filter(caractere -> caractere == '?').count(), pattern).toArray();
        return jdbcTemplate.queryForList(sql, motifs);
    }


    public List<Map<String, Object>> findByAgentId(Long employeId) {

        String sql = """
            SELECT
                d.id,
                d.reference_document,
                d.objet,
                d.date_document,
                d.date_effet,
                d.statut,
                (d.statut = 'ACCEPTE' AND d.date_effet <= CURRENT_DATE) AS applicable,
                d.archive_le,
                d.decision_acceptee,
                d.decision_signataire,
                d.decision_date,
                d.decision_motif,
                d.fichier_path,
                d.observation,

                d.type_document_id,
                td.code AS type_document_code,
                td.libelle AS type_document,

                d.employe_id,
                e.matricule AS agent_matricule,
                e.nom AS agent_nom,
                e.prenom AS agent_prenom

            FROM document d

            LEFT JOIN type_document td
                ON td.id = d.type_document_id

            LEFT JOIN employe e
                ON e.id = d.employe_id

            WHERE d.employe_id = ?

            ORDER BY
                d.date_document DESC NULLS LAST,
                d.id DESC
            """;

        return jdbcTemplate.queryForList(
                sql,
                employeId
        );
    }

    public boolean existsEmploye(Long employeId) {

        String sql = """
            SELECT EXISTS(
                SELECT 1
                FROM employe
                WHERE id = ?
            )
            """;

        Boolean result =
                jdbcTemplate.queryForObject(
                        sql,
                        Boolean.class,
                        employeId
                );

        return Boolean.TRUE.equals(result);
    }

    public boolean existsTypeDocument(
            Integer typeDocumentId
    ) {

        String sql = """
            SELECT EXISTS(
                SELECT 1
                FROM type_document
                WHERE id = ?
            )
            """;

        Boolean result =
                jdbcTemplate.queryForObject(
                        sql,
                        Boolean.class,
                        typeDocumentId
                );

        return Boolean.TRUE.equals(result);
    }

    /**
     * Le plus grand numéro de référence déjà donné cette année (DOC-AAAA-NNNNN), 0 s'il n'y en a pas.
     * La numérotation repart à 1 chaque année et ne réutilise jamais un numéro.
     */
    public long dernierNumeroDeLAnnee(int annee) {
        Long numero = jdbcTemplate.queryForObject("""
            SELECT COALESCE(MAX(CAST(split_part(reference_document, '-', 3) AS BIGINT)), 0)
            FROM document
            WHERE reference_document ~ ('^DOC-' || ? || '-[0-9]+$')
            """, Long.class, String.valueOf(annee));
        return numero == null ? 0 : numero;
    }

    public long countDocuments() {

        String sql = """
            SELECT COUNT(*)
            FROM document
            """;

        Long count =
                jdbcTemplate.queryForObject(
                        sql,
                        Long.class
                );

        return count != null ? count : 0L;
    }

    private RowMapper<TypeDocument> typeDocumentRowMapper() {
        return (resultSet, rowNumber) -> new TypeDocument(
                resultSet.getObject("id", Integer.class),
                resultSet.getString("code"),
                resultSet.getString("libelle"),
                resultSet.getString("description"),
                resultSet.getObject("date_debut_validite", LocalDate.class),
                resultSet.getObject("date_fin_validite", LocalDate.class),
                resultSet.getObject("destinataire_poste_id", Integer.class),
                resultSet.getString("destinataire_fonction"),
                resultSet.getString("destinataire_titulaire")
        );
    }

    /**
     * La fonction d'un poste, telle qu'une lettre la nomme : « Chef du Service du
     * Personnel », « Chef de la Division du Contentieux », « Directeur, Direction
     * Financière » ; un poste qui ne dirige rien garde son service. Alias p, s, di ;
     * la structure dirigée vient de la vue responsabilite.
     */
    static final String FONCTION_POSTE = """
            CASE
                WHEN p.id IS NULL THEN NULL
                ELSE COALESCE(
                    (SELECT CASE r.niveau
                                WHEN 'SERVICE' THEN 'Chef du ' || r.structure
                                WHEN 'DIVISION' THEN 'Chef de la ' || r.structure
                                WHEN 'GENERALE' THEN p.intitule
                                ELSE p.intitule || ', ' || r.structure END
                     FROM responsabilite r WHERE r.poste_id = p.id LIMIT 1),
                    p.intitule || COALESCE(', ' || COALESCE(s.nom, di.nom), ''))
            END""";

    /** Un poste de décision : Directeur Général, directeur ou chef de service (désigné). Alias p. */
    static final String POSTE_DE_DECISION = """
            EXISTS (SELECT 1 FROM responsabilite r WHERE r.poste_id = p.id
                    AND r.niveau IN ('GENERALE', 'DIRECTION', 'SERVICE'))""";

    /** Le Directeur Général, puis les directeurs, puis les chefs de service. Alias p. */
    static final String RANG_DECISION = """
            (SELECT MIN(r.rang) FROM responsabilite r WHERE r.poste_id = p.id)""";

    /** Le titulaire actuel du poste p (prénom et nom), s'il y en a un. */
    static final String TITULAIRE_POSTE = """
            (SELECT BTRIM(CONCAT_WS(' ', e.prenom, e.nom))
             FROM affectation a JOIN employe e ON e.id = a.employe_id
             WHERE a.poste_id = p.id AND a.date_fin IS NULL
             ORDER BY a.date_debut DESC, a.id DESC
             LIMIT 1)""";

    /** Les postes de décision (directeurs, chefs de service désignés), leur fonction et leur titulaire. */
    public List<Map<String, Object>> destinatairesPossibles() {
        return jdbcTemplate.queryForList("""
                SELECT p.id AS poste_id, %1$s AS fonction, %2$s AS titulaire
                FROM poste p
                LEFT JOIN service s ON s.id = p.service_id
                LEFT JOIN direction di ON di.id = s.direction_id
                WHERE %3$s
                ORDER BY %4$s, 2
                """.formatted(FONCTION_POSTE, TITULAIRE_POSTE, POSTE_DE_DECISION, RANG_DECISION));
    }

    /** Change le poste décideur d'un type de demande (null : aucun par défaut). */
    public boolean changerDestinataireType(Integer typeDocumentId, Integer posteId) {
        return jdbcTemplate.update("UPDATE type_document SET destinataire_poste_id = ? WHERE id = ?",
                posteId, typeDocumentId) == 1;
    }

    /** Un poste de décision existe-t-il sous cet identifiant ? */
    public boolean estPosteDeDecision(Integer posteId) {
        Boolean existe = jdbcTemplate.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM poste p WHERE p.id = ? AND %s)
                """.formatted(POSTE_DE_DECISION), Boolean.class, posteId);
        return Boolean.TRUE.equals(existe);
    }

    private RowMapper<Document> documentRowMapper() {
        return (resultSet, rowNumber) -> new Document(
                resultSet.getObject("id", Integer.class),
                resultSet.getString("reference_document"),
                resultSet.getObject("type_document_id", Integer.class),
                resultSet.getObject("employe_id", Integer.class),
                resultSet.getString("destinataire"),
                resultSet.getString("objet"),
                resultSet.getObject("date_document", LocalDate.class),
                resultSet.getObject("date_effet", LocalDate.class),
                resultSet.getString("statut"),
                resultSet.getString("fichier_path"),
                resultSet.getString("observation"),
                resultSet.getObject("date_creation", OffsetDateTime.class),
                lireDonnees(resultSet),
                resultSet.getObject("auteur_id", Integer.class),
                lireDecision(resultSet),
                null,
                lireArchivage(resultSet)
        );
    }

    /** La décision saisie, ou rien tant que la demande attend sa réponse. */
    private static com.assistantrh.assistant_rh_api.model.DocumentDecision lireDecision(ResultSet resultSet)
            throws SQLException {
        LocalDate date = resultSet.getObject("decision_date", LocalDate.class);
        if (date == null) {
            return null;
        }
        return new com.assistantrh.assistant_rh_api.model.DocumentDecision(
                Boolean.TRUE.equals(resultSet.getObject("decision_acceptee", Boolean.class)),
                resultSet.getString("decision_signataire"),
                date,
                resultSet.getString("decision_motif"),
                resultSet.getObject("decision_saisie_par", Integer.class),
                resultSet.getString("decision_saisie_par_nom"),
                resultSet.getObject("decision_saisie_le", OffsetDateTime.class)
        );
    }

    /** Le rangement aux archives, ou rien pour un document qui n'y est pas. */
    private static com.assistantrh.assistant_rh_api.model.DocumentArchivage lireArchivage(ResultSet resultSet)
            throws SQLException {
        OffsetDateTime le = resultSet.getObject("archive_le", OffsetDateTime.class);
        if (le == null) {
            return null;
        }
        return new com.assistantrh.assistant_rh_api.model.DocumentArchivage(
                le, resultSet.getObject("archive_par", Integer.class), resultSet.getString("archive_par_nom"));
    }

    private Map<String, Object> lireDonnees(ResultSet resultSet)
            throws SQLException {
        try {
            return objectMapper.readValue(
                    resultSet.getString("donnees"),
                    new TypeReference<>() {
                    }
            );
        } catch (JacksonException exception) {
            throw new SQLException(
                    "Les données JSONB du document sont invalides.",
                    exception
            );
        }
    }

    /**
     * Le jour où l'agent atteint la durée de service qu'exige la retraite
     * (donnée du type de document RETRAITE) ; vide sans date d'embauche.
     */
    public Optional<java.time.LocalDate> dateRetraitePossible(Integer employeId) {
        return jdbcTemplate.queryForList("""
                SELECT (e.date_embauche
                        + MAKE_INTERVAL(years => td.anciennete_service_min_annees))::date
                FROM employe e
                CROSS JOIN type_document td
                WHERE e.id = ?
                  AND td.code = 'RETRAITE'
                  AND e.date_embauche IS NOT NULL
                  AND td.anciennete_service_min_annees IS NOT NULL
                """, java.time.LocalDate.class, employeId).stream().findFirst();
    }

    /** Les années de service qu'exige la retraite (donnée), si elles sont renseignées. */
    public Optional<Integer> ancienneteRetraiteAnnees() {
        return jdbcTemplate.queryForList("""
                SELECT anciennete_service_min_annees FROM type_document
                WHERE code = 'RETRAITE' AND anciennete_service_min_annees IS NOT NULL
                """, Integer.class).stream().findFirst();
    }

    /**
     * Les signataires possibles d'une décision : les agents en activité qui
     * occupent le poste désigné d'un directeur ou d'un chef de service, avec leur
     * libellé prêt à afficher (« Nom — Chef du Service du Personnel »).
     */
    public List<Map<String, Object>> signatairesPossibles() {
        return jdbcTemplate.queryForList("""
                SELECT BTRIM(CONCAT_WS(' ', e.prenom, e.nom)) AS nom, p.intitule AS poste,
                       s.nom AS service, di.nom AS direction,
                       CONCAT(BTRIM(CONCAT_WS(' ', e.prenom, e.nom)), ' — ', %1$s) AS libelle
                FROM affectation a
                JOIN employe e ON e.id = a.employe_id AND agent_en_activite(e.id)
                JOIN poste p ON p.id = a.poste_id
                JOIN service s ON s.id = a.service_id
                LEFT JOIN direction di ON di.id = s.direction_id
                WHERE a.date_fin IS NULL
                  AND %2$s
                ORDER BY %3$s, di.nom, s.nom, e.nom
                """.formatted(FONCTION_POSTE, POSTE_DE_DECISION, RANG_DECISION));
    }

    /**
     * Une autre demande encore ouverte (sans réponse ou acceptée) de cet agent pour
     * la même opération, plus ancienne que documentId (toutes, à la création) ;
     * pour un congé, seulement si ses dates chevauchent [debut, fin]. Sa référence.
     */
    public Optional<String> demandeOuverteEnDouble(Integer employeId, String typeCode, Long documentId,
                                                   LocalDate debut, LocalDate fin) {
        boolean conge = "CONGE".equals(typeCode);
        return jdbcTemplate.queryForList("""
                SELECT d.reference_document
                FROM document d JOIN type_document td ON td.id = d.type_document_id
                WHERE d.employe_id = ? AND td.code = ? AND d.statut IN ('CREE', 'ACCEPTE')
                  AND d.id < COALESCE(CAST(? AS BIGINT), 9223372036854775807)
                  AND (NOT CAST(? AS BOOLEAN)
                       OR ((d.donnees ->> 'dateDebut')::date <= CAST(? AS DATE)
                           AND (d.donnees ->> 'dateFin')::date >= CAST(? AS DATE)))
                ORDER BY d.date_creation, d.id
                LIMIT 1
                """, String.class, employeId, typeCode, documentId, conge,
                conge ? Date.valueOf(fin) : null, conge ? Date.valueOf(debut) : null).stream().findFirst();
    }

    /**
     * Un congé déjà pris, ou une demande de congé acceptée (autre que documentIdExclu),
     * qui couvre une partie de [debut, fin] pour cet agent : ses dates (« du … au … »).
     */
    public Optional<String> congeEnConflit(Integer employeId, LocalDate debut, LocalDate fin, Long documentIdExclu) {
        return jdbcTemplate.queryForList("""
                SELECT periode FROM (
                    SELECT c.date_debut AS debut,
                           'du ' || to_char(c.date_debut, 'DD/MM/YYYY') || ' au ' || to_char(c.date_fin, 'DD/MM/YYYY') AS periode
                    FROM conge c
                    WHERE c.employe_id = ? AND c.date_debut <= ? AND c.date_fin >= ?
                    UNION ALL
                    SELECT (d.donnees ->> 'dateDebut')::date,
                           'du ' || to_char((d.donnees ->> 'dateDebut')::date, 'DD/MM/YYYY')
                               || ' au ' || to_char((d.donnees ->> 'dateFin')::date, 'DD/MM/YYYY')
                               || ' (demande ' || d.reference_document || ' acceptée)'
                    FROM document d
                    JOIN type_document t ON t.id = d.type_document_id
                    WHERE t.code = 'CONGE' AND d.statut = 'ACCEPTE' AND d.employe_id = ?
                      AND d.id <> COALESCE(CAST(? AS BIGINT), -1)
                      AND (d.donnees ->> 'dateDebut')::date <= ? AND (d.donnees ->> 'dateFin')::date >= ?
                ) conflits
                ORDER BY debut
                LIMIT 1
                """, String.class,
                employeId, Date.valueOf(fin), Date.valueOf(debut),
                employeId, documentIdExclu, Date.valueOf(fin), Date.valueOf(debut)).stream().findFirst();
    }
}
