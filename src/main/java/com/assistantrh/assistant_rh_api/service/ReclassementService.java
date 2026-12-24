package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.exception.ReclassementException;
import com.assistantrh.assistant_rh_api.repository.DiplomeRepository;
import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import com.assistantrh.assistant_rh_api.repository.ReclassementRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Reclassement : un diplôme plus élevé fait passer l'agent dans une autre
 * catégorie. Il garde son type d'emploi (son parcours) ; son grade devient celui
 * de ce parcours dont l'indice, dans la colonne de la nouvelle catégorie, est
 * égal à son indice actuel, sinon le premier supérieur (GradeParIndice).
 */
@Service
public class ReclassementService {

    /** Les brouillons d'e-mail à l'agent (facultatif : absent dans les tests unitaires). */
    private MessageAgentService messages;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setMessages(MessageAgentService messages) {
        this.messages = messages;
    }

    private final DiplomeRepository diplomeRepository;
    private final SituationCarriereRepository situationRepository;
    private final EmployeRepository employeRepository;
    private final UtilisateurRepository utilisateurRepository;
    private final ActiviteService activiteService;
    private final ReclassementRepository reclassementRepository;

    public ReclassementService(
            DiplomeRepository diplomeRepository,
            SituationCarriereRepository situationRepository,
            EmployeRepository employeRepository,
            UtilisateurRepository utilisateurRepository,
            ActiviteService activiteService
    ) {
        this(diplomeRepository, situationRepository, employeRepository,
                utilisateurRepository, activiteService, null);
    }

    @Autowired
    public ReclassementService(
            DiplomeRepository diplomeRepository,
            SituationCarriereRepository situationRepository,
            EmployeRepository employeRepository,
            UtilisateurRepository utilisateurRepository,
            ActiviteService activiteService,
            ReclassementRepository reclassementRepository
    ) {
        this.diplomeRepository = diplomeRepository;
        this.situationRepository = situationRepository;
        this.employeRepository = employeRepository;
        this.utilisateurRepository = utilisateurRepository;
        this.activiteService = activiteService;
        this.reclassementRepository = reclassementRepository;
    }

    public Map<String, Object> proposer(Integer employeId, Integer acteurId) {
        verifierSpers(acteurId);
        verifierEmployeId(employeId);
        return formaterProposition(construireEtat(employeId));
    }

    /**
     * La même proposition, pour une demande de reclassement : la lettre peut être
     * préparée pour l'agent, ses droits sont vérifiés par la création de la demande.
     */
    public Map<String, Object> analyser(Integer employeId) {
        return analyser(employeId, null);
    }

    /** depart : la situation d'où partir (demande à la suite d'une autre), ou null pour l'actuelle. */
    public Map<String, Object> analyser(Integer employeId, PointDeDepart depart) {
        verifierEmployeId(employeId);
        return formaterProposition(construireEtat(employeId, depart));
    }

    /** Ce qui empêche de décider un reclassement pour l'agent : vide s'il en faut un. */
    public java.util.Optional<String> empechement(Integer employeId) {
        verifierEmployeId(employeId);
        EtatReclassement etat = construireEtat(employeId);
        return etat.changementNecessaire()
                ? java.util.Optional.empty()
                : java.util.Optional.of(raisonSansReclassement(etat));
    }

    /** referenceActe : la décision signée qui décide le reclassement. */
    @Transactional
    public Map<String, Object> confirmer(
            Integer employeId,
            Integer acteurId,
            LocalDate dateEffet,
            String referenceActe
    ) {
        verifierSpers(acteurId);
        verifierEmployeId(employeId);
        if (!situationRepository.verrouillerEmploye(employeId)) {
            throw erreur("EMPLOYE_NOT_FOUND", HttpStatus.NOT_FOUND,
                    "L'agent demandé n'existe pas.");
        }

        EtatReclassement etat = construireEtat(employeId);
        // Rien à décider : un refus clair plutôt qu'un succès sans effet.
        if (!etat.changementNecessaire()) {
            throw erreur("ALREADY_CLASSIFIED", HttpStatus.CONFLICT,
                    raisonSansReclassement(etat));
        }

        LocalDate effet = dateEffet == null ? LocalDate.now() : dateEffet;
        if (effet.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException(
                    "La date d'effet ne peut pas être future."
            );
        }

        Optional<Map<String, Object>> situation =
                situationRepository.findSituationActuelle(employeId);
        Integer historiqueAvantId = situation.map(row ->
                convertirEnInteger(row.get("historique_id"))).orElse(null);
        Integer historiqueApresId = historiqueAvantId;
        if (situation.isEmpty()) {
            Optional<Map<String, Object>> ouverte =
                    situationRepository.findDerniereSituationOuverte(employeId);
            if (ouverte.isPresent()) {
                LocalDate debutOuvert = convertirDate(ouverte.get().get("date_debut"));
                if (debutOuvert.isAfter(effet)) {
                    throw erreur("CAREER_HISTORY_INCONSISTENT",
                            HttpStatus.CONFLICT,
                            "Une période de carrière future empêche d'enregistrer le reclassement à cette date.");
                }
            }
        } else {
            Map<String, Object> actuelle = situation.get();
            Integer categorieHistorique =
                    convertirEnInteger(actuelle.get("categorie_id"));
            if (categorieHistorique != null
                    && !categorieHistorique.equals(etat.categorieActuelleId())) {
                throw erreur("CAREER_HISTORY_INCONSISTENT",
                        HttpStatus.CONFLICT,
                        "La catégorie de la période de carrière active ne correspond pas à celle de l'agent.");
            }

            LocalDate debut = convertirDate(actuelle.get("date_debut"));
            if (effet.isBefore(debut)) {
                throw erreur("CAREER_DATE_CONFLICT", HttpStatus.CONFLICT,
                        "La date d'effet ne peut pas précéder le début de la période de carrière active.");
            }
            Integer historiqueId =
                    convertirEnInteger(actuelle.get("historique_id"));
            if (effet.equals(debut)) {
                if (situationRepository.modifierCategorieSituation(
                        historiqueId, etat.categorieCibleId(), etat.echelonCibleId()
                ) != 1) {
                    throw erreur("CAREER_HISTORY_UPDATE_FAILED",
                            HttpStatus.CONFLICT,
                            "La catégorie de l'historique de carrière n'a pas pu être mise à jour.");
                }
            } else {
                if (situationRepository.enregistrerCategorieSituation(
                        historiqueId, etat.categorieActuelleId()
                ) != 1) {
                    throw erreur("CAREER_HISTORY_UPDATE_FAILED",
                            HttpStatus.CONFLICT,
                            "La catégorie historique n'a pas pu être préservée avant le reclassement.");
                }
                if (situationRepository.fermerSituation(
                        historiqueId, Date.valueOf(effet.minusDays(1))
                ) != 1) {
                    throw erreur("CAREER_HISTORY_UPDATE_FAILED",
                            HttpStatus.CONFLICT,
                            "La période de carrière active n'a pas pu être clôturée.");
                }
            }
        }

        if (employeRepository.updateCategorie(
                employeId, etat.categorieActuelleId(), etat.categorieCibleId()
        ) != 1) {
            throw erreur("CLASSIFICATION_UPDATE_FAILED",
                    HttpStatus.CONFLICT,
                    "La catégorie de l'agent a changé pendant le traitement; le reclassement n'a pas été appliqué.");
        }

        if (situation.isPresent()
                && !effet.equals(convertirDate(situation.get().get("date_debut")))) {
            if (situationRepository.creerSituation(
                    employeId,
                    etat.categorieCibleId(),
                    etat.echelonCibleId(),
                    Date.valueOf(effet)
            ) != 1) {
                throw erreur("CAREER_HISTORY_UPDATE_FAILED",
                        HttpStatus.CONFLICT,
                        "La nouvelle période de carrière n'a pas pu être créée.");
            }
            historiqueApresId = situationRepository.findSituationActuelle(employeId)
                    .map(row -> convertirEnInteger(row.get("historique_id"))).orElse(null);
        }

        Integer activiteId = activiteService.enregistrer(
                acteurId, employeId, "MODIFICATION",
                construireDescriptionAudit(etat, effet)
                        + (referenceActe == null ? "" : " " + referenceActe + ".")
        );
        if (reclassementRepository != null) {
            int inserted = reclassementRepository.enregistrer(
                    employeId, activiteId,
                    convertirEnInteger(etat.diplome().get("employe_diplome_id")),
                    historiqueAvantId, historiqueApresId,
                    etat.categorieActuelleId(), etat.categorieCibleId(),
                    etat.corpsActuelId(), etat.corpsCibleId(), Date.valueOf(effet),
                    // Le grade d'avant et d'après, gardés ici : la période de carrière peut être
                    // modifiée sur place (même date d'effet) et ne le dirait plus.
                    etat.situation() == null ? null : convertirEnInteger(etat.situation().get("echelon_id")),
                    etat.echelonCibleId()
            );
            if (inserted != 1) {
                throw erreur("RECLASSEMENT_HISTORY_WRITE_FAILED",
                        HttpStatus.CONFLICT,
                        "L'historique détaillé du reclassement n'a pas pu être enregistré.");
            }
        }
        if (messages != null) {
            messages.reclassementEnregistre(employeId, effet);
        }
        return formaterResultat(etat, true, effet);
    }

    public List<Map<String, Object>> obtenirHistorique(Integer employeId, Integer acteurId) {
        verifierSpers(acteurId);
        verifierEmployeId(employeId);
        if (!situationRepository.verrouillerEmploye(employeId)) {
            throw erreur("EMPLOYE_NOT_FOUND", HttpStatus.NOT_FOUND,
                    "L'agent demandé n'existe pas.");
        }
        if (reclassementRepository == null) {
            return List.of();
        }
        return reclassementRepository.historiqueEmploye(employeId);
    }

    private EtatReclassement construireEtat(Integer employeId) {
        return construireEtat(employeId, null);
    }

    private EtatReclassement construireEtat(Integer employeId, PointDeDepart depart) {
        Map<String, Object> employe = depart != null ? depart.employe() : employeRepository.findById(employeId)
                .orElseThrow(() -> erreur("EMPLOYE_NOT_FOUND",
                        HttpStatus.NOT_FOUND,
                        "L'agent demandé n'existe pas."));
        List<Map<String, Object>> diplomes =
                diplomeRepository.findDiplomesValidesPourReclassement(employeId);
        if (diplomes.isEmpty()) {
            throw erreur("NO_VALID_DIPLOMA", HttpStatus.UNPROCESSABLE_ENTITY,
                    "L'agent ne possède aucun diplôme exploitable et valide.");
        }
        if (diplomes.stream().anyMatch(
                diplome -> diplome.get("ordre_academique") == null
        )) {
            throw erreur("ACADEMIC_ORDER_MISSING",
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "L'ordre académique d'au moins un diplôme valide n'est pas défini; le diplôme de référence ne peut pas être déterminé.");
        }

        Map<String, Object> reference = diplomes.stream()
                .max(comparateurDiplome())
                .orElseThrow();
        if (reference.get("categorie_id") == null) {
            throw erreur("TARGET_CATEGORY_MISSING",
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "Le niveau du diplôme de référence ne possède pas de catégorie associée.");
        }
        if (reference.get("corps_id") == null) {
            throw erreur("TARGET_CORPS_MISSING",
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "La catégorie cible du diplôme de référence ne possède pas de corps associé.");
        }

        Map<String, Object> situation = depart != null ? depart.situation() : situationRepository
                .findSituationActuelle(employeId).orElse(null);
        Integer categorieActuelleId =
                convertirEnInteger(employe.get("categorie_id"));
        Integer corpsActuelId = convertirEnInteger(employe.get("corps_id"));
        Integer categorieCibleId =
                convertirEnInteger(reference.get("categorie_id"));
        Integer corpsCibleId = convertirEnInteger(reference.get("corps_id"));
        if (categorieActuelleId != null
                && categorieActuelleId.equals(categorieCibleId)
                && !objetsEgaux(corpsActuelId, corpsCibleId)) {
            throw erreur("CLASSIFICATION_INCONSISTENT", HttpStatus.CONFLICT,
                    "Le corps dérivé de la catégorie actuelle ne correspond pas au corps de la catégorie cible.");
        }

        // Un reclassement ne fait que monter : l'agent garde sa catégorie quand
        // celle de son diplôme le plus élevé est au-dessous (rang des catégories).
        boolean diplomeInferieur = false;
        if (categorieActuelleId != null && !categorieActuelleId.equals(categorieCibleId)) {
            Integer rangActuel = convertirEnInteger(employe.get("categorie_rang"));
            Integer rangCible = convertirEnInteger(reference.get("categorie_rang"));
            if (rangActuel == null || rangCible == null) {
                throw erreur("CATEGORY_RANK_MISSING", HttpStatus.UNPROCESSABLE_ENTITY,
                        "Le rang d'une catégorie n'est pas défini : SYGPERS ne peut pas savoir si le diplôme fait monter l'agent.");
            }
            diplomeInferieur = rangCible < rangActuel;
        }

        // Le grade dans la colonne de la nouvelle catégorie, sans changer de parcours.
        Map<String, Object> gradeCible = null;
        if (!diplomeInferieur && situation != null && categorieCibleId != null
                && !categorieCibleId.equals(categorieActuelleId)) {
            gradeCible = GradeParIndice.retenu(
                    situationRepository.findGradesDuParcours(
                            (String) situation.get("parcours_code"), categorieCibleId),
                    convertirEnInteger(situation.get("indice"))
            ).orElse(null);
        }

        return new EtatReclassement(
                employe, reference, situation,
                categorieActuelleId, corpsActuelId,
                categorieCibleId, corpsCibleId, gradeCible, diplomeInferieur
        );
    }

    /**
     * Le motif d'une analyse sans reclassement (le premier de ses motifs), sinon
     * celui donné : les vérifications de demande disent la même chose que l'analyse.
     */
    static String motif(Map<String, Object> analyse, String sinon) {
        return analyse.get("motifs") instanceof List<?> motifs && !motifs.isEmpty()
                && motifs.get(0) != null ? motifs.get(0).toString() : sinon;
    }

    /** Pourquoi aucun reclassement n'est à faire : déjà classé, ou diplôme d'une catégorie inférieure. */
    private String raisonSansReclassement(EtatReclassement etat) {
        if (etat.diplomeInferieur()) {
            return "Aucun reclassement n'est possible : le diplôme le plus élevé de l'agent ("
                    + valeurAudit(etat.diplome().get("intitule")) + ") correspond à la catégorie "
                    + valeurAudit(etat.diplome().get("categorie_code"))
                    + ", inférieure à sa catégorie actuelle " + valeurAudit(etat.employe().get("categorie"))
                    + ". L'agent la garde : un reclassement ne fait jamais descendre.";
        }
        return "Aucun reclassement n'est nécessaire : la situation de l'agent correspond déjà à ses diplômes.";
    }

    private Comparator<Map<String, Object>> comparateurDiplome() {
        return Comparator
                .comparing(
                        (Map<String, Object> row) ->
                                convertirEnInteger(row.get("ordre_academique"))
                )
                .thenComparing(
                        row -> lireDateNullable(row.get("date_obtention")),
                        Comparator.nullsFirst(Comparator.naturalOrder())
                )
                .thenComparing(
                        row -> convertirEnInteger(row.get("employe_diplome_id"))
                );
    }

    private Map<String, Object> formaterProposition(EtatReclassement etat) {
        Map<String, Object> result = new LinkedHashMap<>();
        boolean changement = etat.changementNecessaire();
        result.put("employeId", etat.employeId());
        result.put("diplomeRetenu", formaterDiplome(etat.diplome()));
        result.put("situationActuelle", formaterSituation(etat));
        result.put("situationProposee", formaterSituationCible(etat));
        result.put("eligible", changement);
        result.put("resultCode", changement ? "RECLASSIFICATION_REQUIRED"
                : "ALREADY_CLASSIFIED");
        result.put("motifs", changement ? List.of() : List.of(raisonSansReclassement(etat)));
        return result;
    }

    private Map<String, Object> formaterResultat(
            EtatReclassement etat,
            boolean changement,
            LocalDate effet
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("changed", changement);
        result.put("resultCode", changement ? "RECLASSIFIED"
                : "ALREADY_CLASSIFIED");
        result.put("message", changement
                ? "Le reclassement de l'agent a été effectué."
                : "Aucun reclassement nécessaire : l'agent est déjà classé conformément à son diplôme de référence.");
        result.put("employeId", etat.employeId());
        result.put("matricule", etat.employe().get("matricule"));
        result.put("diplomeReference", formaterDiplome(etat.diplome()));
        result.put("ancienneCategorie", classification(
                etat.categorieActuelleId(),
                etat.employe().get("categorie"),
                etat.corpsActuelId(),
                etat.employe().get("corps"),
                etat.employe().get("corps_libelle")
        ));
        result.put("nouvelleCategorie", classification(
                etat.categorieCibleId(),
                etat.diplome().get("categorie_code"),
                etat.corpsCibleId(),
                etat.diplome().get("corps_code"),
                etat.diplome().get("corps_libelle")
        ));
        result.put("dateEffet", effet);
        result.put("dateOperation", LocalDateTime.now());
        return result;
    }

    private Map<String, Object> formaterDiplome(Map<String, Object> diplome) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("employeDiplomeId", diplome.get("employe_diplome_id"));
        result.put("intitule", diplome.get("intitule"));
        result.put("niveauId", diplome.get("niveau_id"));
        result.put("niveau", diplome.get("niveau"));
        result.put("ordreAcademique", diplome.get("ordre_academique"));
        result.put("dateObtention", diplome.get("date_obtention"));
        return result;
    }

    private Map<String, Object> formaterSituation(EtatReclassement etat) {
        Map<String, Object> result = classification(
                etat.categorieActuelleId(),
                etat.employe().get("categorie"),
                etat.corpsActuelId(),
                etat.employe().get("corps"),
                etat.employe().get("corps_libelle")
        );
        if (etat.situation() != null) {
            result.put("historiqueId", etat.situation().get("historique_id"));
            result.put("echelonId", etat.situation().get("echelon_id"));
            result.put("gradeCode", etat.situation().get("grade_code"));
            result.put("gradeLibelle", etat.situation().get("grade_libelle"));
            result.put("indice", etat.situation().get("indice"));
            result.put("dateDebut", etat.situation().get("date_debut"));
        }
        return result;
    }

    private Map<String, Object> formaterSituationCible(EtatReclassement etat) {
        if (etat.diplomeInferieur()) {
            return formaterSituation(etat);
        }
        Map<String, Object> result = classification(
                etat.categorieCibleId(),
                etat.diplome().get("categorie_code"),
                etat.corpsCibleId(),
                etat.diplome().get("corps_code"),
                etat.diplome().get("corps_libelle")
        );
        if (etat.gradeCible() != null) {
            result.put("echelonId", etat.gradeCible().get("echelon_id"));
            result.put("gradeCode", etat.gradeCible().get("code"));
            result.put("gradeLibelle", etat.gradeCible().get("libelle"));
            result.put("indice", etat.gradeCible().get("indice"));
        }
        return result;
    }

    private Map<String, Object> classification(
            Integer categorieId,
            Object categorieCode,
            Integer corpsId,
            Object corpsCode,
            Object corpsLibelle
    ) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("categorieId", categorieId);
        result.put("categorieCode", categorieCode);
        result.put("corpsId", corpsId);
        result.put("corpsCode", corpsCode);
        result.put("corpsLibelle", corpsLibelle);
        return result;
    }

    /**
     * Le texte du journal : court et lisible (« Reclassement de l'agent SPERS-004
     * selon le diplôme Licence : catégorie IV vers V, grade 1C1E vers 2C2E, à
     * compter du 22/12/2026. »). Le détail reste dans la table reclassement.
     */
    private String construireDescriptionAudit(EtatReclassement etat, LocalDate effet) {
        Map<String, Object> diplome = etat.diplome();
        String grade = etat.gradeCible() == null || etat.situation() == null ? ""
                : ", grade " + etat.situation().get("grade_code") + " vers " + etat.gradeCible().get("code");
        return "Reclassement de l'agent " + etat.employe().get("matricule")
                + " selon le diplôme " + valeurAudit(diplome.get("intitule"))
                + " : catégorie " + valeurAudit(etat.employe().get("categorie"))
                + " vers " + valeurAudit(diplome.get("categorie_code"))
                + grade
                + ", à compter du " + effet.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ".";
    }

    private String valeurAudit(Object value) {
        return value == null ? "non renseigné" : value.toString();
    }

    private void verifierSpers(Integer acteurId) {
        if (acteurId == null || acteurId <= 0
                || !utilisateurRepository.estAgentSpersActif(acteurId)) {
            throw erreur("FORBIDDEN", HttpStatus.FORBIDDEN,
                    "Seul un agent actif autorisé du Service du Personnel peut déclencher un reclassement.");
        }
    }

    private void verifierEmployeId(Integer employeId) {
        if (employeId == null || employeId <= 0) {
            throw new IllegalArgumentException(
                    "L'identifiant de l'agent est invalide."
            );
        }
    }

    private ReclassementException erreur(
            String code,
            HttpStatus status,
            String message
    ) {
        return new ReclassementException(code, status, message);
    }

    private Integer convertirEnInteger(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return value == null ? null : Integer.valueOf(value.toString());
    }

    private LocalDate lireDateNullable(Object value) {
        return value == null ? null : convertirDate(value);
    }

    private LocalDate convertirDate(Object value) {
        if (value instanceof LocalDate date) {
            return date;
        }
        if (value instanceof java.util.Date date) {
            return new java.sql.Date(date.getTime()).toLocalDate();
        }
        if (value instanceof String date) {
            return LocalDate.parse(date);
        }
        throw new IllegalStateException("La date de carrière est invalide.");
    }

    private boolean objetsEgaux(Object left, Object right) {
        return left == null ? right == null : left.equals(right);
    }

    private record EtatReclassement(
            Map<String, Object> employe,
            Map<String, Object> diplome,
            Map<String, Object> situation,
            Integer categorieActuelleId,
            Integer corpsActuelId,
            Integer categorieCibleId,
            Integer corpsCibleId,
            Map<String, Object> gradeCible,
            boolean diplomeInferieur
    ) {
        /** Le grade après reclassement : celui de la grille, sinon le grade actuel. */
        private Integer echelonCibleId() {
            Object echelon = gradeCible != null ? gradeCible.get("echelon_id")
                    : situation == null ? null : situation.get("echelon_id");
            return echelon instanceof Number number ? number.intValue()
                    : echelon == null ? null : Integer.valueOf(echelon.toString());
        }

        private Integer employeId() {
            Object id = employe.get("id");
            return id instanceof Number number ? number.intValue()
                    : Integer.valueOf(id.toString());
        }

        private boolean changementNecessaire() {
            return !diplomeInferieur
                    && (!Objects.equals(categorieActuelleId, categorieCibleId)
                    || !Objects.equals(corpsActuelId, corpsCibleId));
        }
    }
}
