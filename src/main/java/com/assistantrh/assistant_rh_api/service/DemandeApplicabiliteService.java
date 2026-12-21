package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.AffectationRepository;
import com.assistantrh.assistant_rh_api.repository.DocumentRhRepository;
import com.assistantrh.assistant_rh_api.repository.RetraiteRepository;
import com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Ce qui empêche, définitivement, une demande de produire son effet : la
 * situation de l'agent a changé depuis, il est parti à la retraite, la mutation
 * ne changerait rien… Une seule vérification, appelée à la création de la
 * demande, à l'acceptation, à l'application, et montrée sur les demandes en
 * cours pour qu'on puisse les annuler à temps.
 *
 * Seuls les empêchements définitifs comptent : une date d'effet pas encore
 * atteinte n'en est pas un (la demande attend simplement son jour).
 */
@Service
public class DemandeApplicabiliteService {

    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final SituationCarriereRepository situationRepository;
    private final AffectationRepository affectationRepository;
    private final RetraiteRepository retraiteRepository;
    private final DocumentRhRepository documentRhRepository;
    private final AffectationService affectationService;
    private final CongeService congeService;
    private final TitularisationService titularisationService;

    public DemandeApplicabiliteService(
            SituationCarriereRepository situationRepository,
            AffectationRepository affectationRepository,
            RetraiteRepository retraiteRepository,
            DocumentRhRepository documentRhRepository,
            AffectationService affectationService,
            CongeService congeService,
            TitularisationService titularisationService
    ) {
        this.situationRepository = situationRepository;
        this.affectationRepository = affectationRepository;
        this.retraiteRepository = retraiteRepository;
        this.documentRhRepository = documentRhRepository;
        this.affectationService = affectationService;
        this.congeService = congeService;
        this.titularisationService = titularisationService;
    }

    private com.assistantrh.assistant_rh_api.repository.DecisionProgrammeeRepository decisionsProgrammees;

    /** Les décisions déjà programmées : une demande ne double pas une décision qui attend son jour. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setDecisionsProgrammees(
            com.assistantrh.assistant_rh_api.repository.DecisionProgrammeeRepository decisionsProgrammees) {
        this.decisionsProgrammees = decisionsProgrammees;
    }

    private ReclassementService reclassementService;

    /** Le reclassement proposé, pour vérifier une demande de reclassement (facultatif dans les tests unitaires). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setReclassementService(ReclassementService reclassementService) {
        this.reclassementService = reclassementService;
    }

    /** La même vérification pour une demande enregistrée (ligne de trouverPourCycle). */
    public Optional<String> empechement(Map<String, Object> document) {
        Object id = document.get("id");
        return empechement(
                String.valueOf(document.get("type_code")),
                entier(document.get("employe_id")),
                carte(document.get("donnees")),
                date(document.get("date_effet")),
                id instanceof Number numero ? numero.longValue() : null);
    }

    /**
     * typeCode, agent, données de la demande et date d'effet (demandée ou accordée) ;
     * documentId : la demande elle-même, à ne pas compter contre elle (congé), ou null.
     */
    private static final java.util.Map<String, String> MOTIFS_DEPART = java.util.Map.of(
            "DEMISSION", "démission", "FIN_CONTRAT", "fin de contrat", "DETACHEMENT", "détachement",
            "DISPONIBILITE", "mise en disponibilité", "LICENCIEMENT", "licenciement", "DECES", "décès");

    public Optional<String> empechement(String typeCode, Integer employeId, Map<String, Object> donnees,
                                        LocalDate dateEffet, Long documentId) {
        if (employeId == null) {
            return Optional.of("La demande ne désigne aucun agent.");
        }
        Optional<LocalDate> retraite = retraiteRepository.dateRetraite(employeId);
        if (retraite.isPresent()) {
            return Optional.of("L'agent est parti à la retraite le " + retraite.get().format(JOUR) + ".");
        }
        // Un agent qui a quitté le service (démission, disponibilité, décès…) n'a plus de demande possible.
        Optional<java.util.Map<String, Object>> depart = retraiteRepository.departHorsRetraite(employeId);
        if (depart.isPresent()) {
            Object date = depart.get().get("date_depart");
            LocalDate jour = date instanceof java.sql.Date sql ? sql.toLocalDate() : date instanceof LocalDate d ? d : null;
            String motif = MOTIFS_DEPART.getOrDefault(String.valueOf(depart.get().get("motif")), "départ");
            return Optional.of("L'agent a quitté le service" + (jour == null ? "" : " le " + jour.format(JOUR))
                    + " (" + motif + ").");
        }
        Optional<String> double_ = demandeEnDouble(typeCode, employeId, donnees, documentId);
        if (double_.isPresent()) {
            return double_;
        }
        if (decisionsProgrammees != null
                && java.util.Set.of("AVANCEMENT", "TITULARISATION", "RECLASSEMENT", "MUTATION", "RETRAITE").contains(typeCode)) {
            Optional<Map<String, Object>> programmee = decisionsProgrammees.programmee(employeId, typeCode);
            if (programmee.isPresent()) {
                Object jour = programmee.get().get("date_effet");
                return Optional.of("Une décision est déjà programmée pour cette opération"
                        + (jour instanceof java.sql.Date sql ? " au " + sql.toLocalDate().format(JOUR) : "")
                        + " : annulez-la d'abord si elle ne vaut plus.");
            }
        }
        return switch (typeCode) {
            case "AVANCEMENT" -> empechementSurLaSituation(employeId, donnees, dateEffet, "de l'échelon actuel");
            case "TITULARISATION" -> empechementTitularisation(employeId, donnees, dateEffet);
            case "RECLASSEMENT" -> empechementReclassement(employeId, donnees, dateEffet);
            case "MUTATION" -> empechementMutation(employeId, donnees, dateEffet);
            case "RETRAITE" -> empechementRetraite(employeId, dateEffet);
            case "CONGE" -> empechementConge(employeId, donnees, documentId);
            default -> Optional.empty();
        };
    }

    /**
     * Une seule demande ouverte par opération : la plus ancienne vaut, une demande
     * plus récente de la même opération (pour un congé : sur les mêmes jours) est en double.
     */
    private Optional<String> demandeEnDouble(String typeCode, Integer employeId, Map<String, Object> donnees,
                                             Long documentId) {
        if (!java.util.Set.of("AVANCEMENT", "TITULARISATION", "RECLASSEMENT", "MUTATION", "RETRAITE", "CONGE").contains(typeCode)) {
            return Optional.empty();
        }
        LocalDate debut = date(donnees.get("dateDebut"));
        LocalDate fin = date(donnees.get("dateFin"));
        if ("CONGE".equals(typeCode) && (debut == null || fin == null)) {
            return Optional.empty();
        }
        return documentRhRepository.demandeOuverteEnDouble(employeId, typeCode, documentId, debut, fin)
                .map(reference -> "CONGE".equals(typeCode)
                        ? "La demande de congé " + reference + ", encore en cours, couvre déjà une partie de ces jours."
                        : "La demande " + reference + " est déjà en cours pour cette opération : traitez-la ou annulez-la.");
    }

    /**
     * Le poste, le service et le lieu qu'une demande de mutation vise, complétés
     * par l'affectation actuelle quand la demande ne change que le lieu.
     */
    public record CibleMutation(Integer posteId, Integer serviceId, String lieuTravail) { }

    public CibleMutation cibleMutation(Integer employeId, Map<String, Object> donnees) {
        Map<String, Object> cible = carte(donnees.get("situationDemandee"));
        Integer posteId = entier(cible.get("posteId"));
        Integer serviceId = entier(cible.get("serviceId"));
        String lieu = cible.get("lieuTravail") == null || cible.get("lieuTravail").toString().isBlank()
                ? null : cible.get("lieuTravail").toString();
        if (posteId != null) {
            return new CibleMutation(posteId, serviceId, lieu);
        }
        Map<String, Object> actuelle = affectationRepository.findActiveByEmployeId(employeId);
        if (actuelle == null) {
            throw new IllegalArgumentException("L'agent n'a pas d'affectation en cours à modifier.");
        }
        if (serviceId != null && !Objects.equals(serviceId, entier(actuelle.get("service_id")))) {
            throw new IllegalArgumentException(
                    "Précisez le poste dans le nouveau service : une affectation exige un poste.");
        }
        if (serviceId == null && lieu == null) {
            throw new IllegalArgumentException(
                    "Précisez le service et le poste : une direction seule ne suffit pas.");
        }
        return new CibleMutation(entier(actuelle.get("poste_id")), entier(actuelle.get("service_id")), lieu);
    }

    private Optional<String> empechementMutation(Integer employeId, Map<String, Object> donnees, LocalDate dateEffet) {
        CibleMutation cible;
        try {
            cible = cibleMutation(employeId, donnees);
        } catch (IllegalArgumentException incomplete) {
            return Optional.of(incomplete.getMessage());
        }
        if (cible.serviceId() == null) {
            return Optional.of("Le service visé par la demande est inconnu.");
        }
        return affectationService.empechementMutation(
                employeId, cible.posteId(), cible.serviceId(), cible.lieuTravail(), dateEffet);
    }

    /**
     * Avancement et titularisation partent de la situation enregistrée dans la
     * demande : un avancement, un reclassement ou une titularisation survenu
     * depuis la rend caduque.
     */
    private Optional<String> empechementSurLaSituation(Integer employeId, Map<String, Object> donnees,
                                                       LocalDate dateEffet, String debutDe) {
        Map<String, Object> situation = situationRepository.findSituationActuelle(employeId).orElse(null);
        if (situation == null) {
            return Optional.of("L'agent n'a pas de situation de carrière en cours.");
        }
        Integer echelonDemande = entier(carte(donnees.get("situationActuelle")).get("echelonId"));
        if (echelonDemande == null) {
            return Optional.of("La demande ne précise pas la situation de départ.");
        }
        if (!echelonDemande.equals(entier(situation.get("echelon_id")))) {
            Object code = situation.get("grade_code");
            Object libelle = situation.get("grade_libelle");
            return Optional.of("La situation de carrière de l'agent a changé depuis la demande"
                    + (code == null ? "" : " (grade actuel : " + code + (libelle == null ? "" : " — " + libelle) + ")")
                    + " : elle ne peut plus être appliquée.");
        }
        LocalDate debut = date(situation.get("date_debut"));
        if (dateEffet != null && debut != null && !dateEffet.isAfter(debut)) {
            return Optional.of("La date d'effet (" + dateEffet.format(JOUR) + ") doit être postérieure au début "
                    + debutDe + " (" + debut.format(JOUR) + ").");
        }
        return Optional.empty();
    }

    private Optional<String> empechementTitularisation(Integer employeId, Map<String, Object> donnees,
                                                       LocalDate dateEffet) {
        Optional<String> situation = empechementSurLaSituation(employeId, donnees, dateEffet,
                "de la situation actuelle");
        if (situation.isPresent()) {
            return situation;
        }
        Map<String, Object> analyse = dateEffet == null
                ? titularisationService.analyser(employeId)
                : titularisationService.analyser(employeId, dateEffet);
        return Boolean.TRUE.equals(analyse.get("possible"))
                ? Optional.empty()
                : Optional.of(String.valueOf(analyse.get("raison")));
    }

    /**
     * Reclassement : la situation de départ (échelon et catégorie) n'a pas changé,
     * un reclassement est toujours nécessaire, et il mène à la catégorie demandée
     * (un diplôme ajouté depuis en donnerait une autre : nouvelle demande).
     */
    private Optional<String> empechementReclassement(Integer employeId, Map<String, Object> donnees,
                                                     LocalDate dateEffet) {
        // Un agent sans période de carrière se reclasse aussi : seule sa catégorie compte alors.
        if (carte(donnees.get("situationActuelle")).get("echelonId") != null) {
            Optional<String> situation = empechementSurLaSituation(employeId, donnees, dateEffet,
                    "de la situation actuelle");
            if (situation.isPresent()) {
                return situation;
            }
        }
        if (reclassementService == null) {
            return Optional.empty();
        }
        Map<String, Object> analyse;
        try {
            analyse = reclassementService.analyser(employeId);
        } catch (com.assistantrh.assistant_rh_api.exception.ReclassementException impossible) {
            return Optional.of(impossible.getMessage());
        }
        if (!Boolean.TRUE.equals(analyse.get("eligible"))) {
            return Optional.of("Aucun reclassement n'est plus nécessaire : la situation de l'agent correspond déjà à ses diplômes.");
        }
        Integer categorieDepart = entier(carte(donnees.get("situationActuelle")).get("categorieId"));
        Integer categorieActuelle = entier(carte(analyse.get("situationActuelle")).get("categorieId"));
        if (categorieDepart != null && !categorieDepart.equals(categorieActuelle)) {
            return Optional.of("La catégorie de l'agent a changé depuis la demande : elle ne peut plus être appliquée.");
        }
        Integer categorieDemandee = entier(carte(donnees.get("situationDemandee")).get("categorieId"));
        Integer categorieProposee = entier(carte(analyse.get("situationProposee")).get("categorieId"));
        if (categorieDemandee != null && !categorieDemandee.equals(categorieProposee)) {
            Object code = carte(analyse.get("situationProposee")).get("categorieCode");
            return Optional.of("Les diplômes de l'agent mènent désormais à une autre catégorie"
                    + (code == null ? "" : " (" + code + ")") + " : annulez cette demande et préparez-en une nouvelle.");
        }
        return Optional.empty();
    }

    private Optional<String> empechementRetraite(Integer employeId, LocalDate dateEffet) {
        Optional<LocalDate> possible = documentRhRepository.dateRetraitePossible(employeId);
        if (possible.isEmpty()) {
            return Optional.of("La date d'embauche de l'agent ou la durée de service exigée n'est pas renseignée.");
        }
        if (dateEffet != null && dateEffet.isBefore(possible.get())) {
            return Optional.of("La durée de service exigée sera atteinte le " + possible.get().format(JOUR)
                    + " : le départ ne peut pas la précéder.");
        }
        return Optional.empty();
    }

    private Optional<String> empechementConge(Integer employeId, Map<String, Object> donnees, Long documentId) {
        LocalDate debut = date(donnees.get("dateDebut"));
        LocalDate fin = date(donnees.get("dateFin"));
        if (debut == null || fin == null) {
            return Optional.of("Cette demande de congé ne précise pas ses dates.");
        }
        Optional<String> conflit = documentRhRepository.congeEnConflit(employeId, debut, fin, documentId);
        if (conflit.isPresent()) {
            return Optional.of("L'agent a déjà un congé " + conflit.get() + " sur ces dates.");
        }
        int jours = CongeService.joursCalendaires(debut, fin);
        Object soldeValeur = congeService.analyser(employeId, debut).get("solde");
        if (soldeValeur instanceof BigDecimal solde && solde.compareTo(BigDecimal.valueOf(jours)) < 0) {
            return Optional.of("Solde insuffisant : " + solde.stripTrailingZeros().toPlainString()
                    + " jours disponibles au " + debut.format(JOUR) + ", " + jours + " demandés.");
        }
        // Une nouvelle demande ne prend pas les jours d'un congé déjà accordé plus tard dans l'année.
        if (documentId == null) {
            return congeService.congeAccordeMenace(employeId, debut, jours)
                    .map(conge -> "Ces jours sont réservés : le congé déjà accordé " + conge
                            + ", n'aurait plus un solde suffisant.");
        }
        return Optional.empty();
    }

    private static Integer entier(Object valeur) {
        if (valeur instanceof Number nombre) {
            return nombre.intValue();
        }
        return valeur == null || valeur.toString().isBlank() ? null : Integer.valueOf(valeur.toString());
    }

    private static LocalDate date(Object valeur) {
        if (valeur instanceof LocalDate jour) {
            return jour;
        }
        if (valeur instanceof java.sql.Date jour) {
            return jour.toLocalDate();
        }
        return valeur == null || valeur.toString().isBlank() ? null : LocalDate.parse(valeur.toString().substring(0, 10));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> carte(Object valeur) {
        return valeur instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }
}
