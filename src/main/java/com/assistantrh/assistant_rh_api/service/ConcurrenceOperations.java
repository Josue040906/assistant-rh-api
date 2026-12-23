package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.OperationsEngageesRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Les incompatibilités entre opérations de carrière, en un seul endroit.
 *
 * <p>Chaque opération touche un domaine de la carrière : le grade (avancement,
 * reclassement, titularisation), l'affectation (mutation, échange de postes
 * compris), la fin de carrière (retraite, autre départ) ou l'absence (congé).
 * Une opération engagée, par une demande ouverte (sans réponse ou acceptée) ou
 * par une décision programmée, gèle les opérations des domaines qu'elle touche
 * ({@link #GELE}) :
 * <ul>
 *   <li>une opération sur le grade gèle les autres opérations sur le grade :
 *       elles partent toutes du grade actuel, qu'une seule peut changer à la fois ;</li>
 *   <li>une mutation gèle les mutations ;</li>
 *   <li>une fin de carrière gèle toute autre opération ;</li>
 *   <li>un congé ne gèle rien : deux congés se jugent par leurs jours
 *       (DemandeApplicabiliteService).</li>
 * </ul>
 *
 * <p>La même règle vaut sur tous les chemins : décision directe (appliquée ou
 * programmée), nouvelle demande, réponse et application d'une demande,
 * échéance d'une demande acceptée, et donc Band'IAkam, qui passe par les mêmes
 * adresses. Le gel tombe dès que l'opération engagée est refusée, annulée ou
 * appliquée. La plus ancienne vaut : une demande déjà enregistrée n'est gelée
 * que par une demande plus ancienne ou par une décision programmée.
 *
 * <p>Une nouvelle opération s'ajoute en lui donnant son domaine dans
 * {@link #DOMAINES} ; une nouvelle incompatibilité, en complétant {@link #GELE}.
 */
@Service
public class ConcurrenceOperations {

    /** Ce qu'une opération change dans la carrière. */
    public enum Domaine { GRADE, AFFECTATION, FIN_DE_CARRIERE, ABSENCE }

    /** Le domaine de chaque opération de carrière. */
    static final Map<String, Domaine> DOMAINES = Map.of(
            "AVANCEMENT", Domaine.GRADE,
            "RECLASSEMENT", Domaine.GRADE,
            "TITULARISATION", Domaine.GRADE,
            "MUTATION", Domaine.AFFECTATION,
            "RETRAITE", Domaine.FIN_DE_CARRIERE,
            "DEPART", Domaine.FIN_DE_CARRIERE,
            "CONGE", Domaine.ABSENCE);

    /** Les domaines qu'une opération engagée gèle. */
    static final Map<Domaine, Set<Domaine>> GELE = Map.of(
            Domaine.GRADE, EnumSet.of(Domaine.GRADE),
            Domaine.AFFECTATION, EnumSet.of(Domaine.AFFECTATION),
            Domaine.FIN_DE_CARRIERE, EnumSet.allOf(Domaine.class),
            Domaine.ABSENCE, EnumSet.noneOf(Domaine.class));

    /** Les opérations, dans l'ordre où l'état de l'agent les présente. */
    public static final List<String> OPERATIONS = List.of(
            "AVANCEMENT", "RECLASSEMENT", "TITULARISATION", "MUTATION", "RETRAITE", "DEPART", "CONGE");

    private static final Map<String, String> NOMS = Map.of(
            "AVANCEMENT", "d'avancement",
            "RECLASSEMENT", "de reclassement",
            "TITULARISATION", "de titularisation",
            "MUTATION", "de mutation",
            "RETRAITE", "de retraite",
            "DEPART", "de départ",
            "CONGE", "de congé");

    /** Le nom d'une décision dans les messages : « L'avancement d'échelon », « La mutation »… */
    static final Map<String, String> DECISIONS = Map.of(
            "AVANCEMENT", "L'avancement d'échelon",
            "RECLASSEMENT", "Le reclassement",
            "TITULARISATION", "La titularisation",
            "MUTATION", "La mutation",
            "RETRAITE", "Le départ à la retraite",
            "DEPART", "Le départ");

    private static final Set<String> FEMININS = Set.of("TITULARISATION", "MUTATION");
    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** Une opération engagée : une demande ouverte ou une décision programmée. */
    public record Engagement(String nature, long id, String operation, String reference, String statut,
                             LocalDate dateEffet) {

        boolean demande() {
            return "DEMANDE".equals(nature);
        }
    }

    private final OperationsEngageesRepository repository;

    public ConcurrenceOperations(OperationsEngageesRepository repository) {
        this.repository = repository;
    }

    /** Vrai si une opération engagée gèle l'opération visée. */
    public static boolean gele(String engagee, String visee) {
        Domaine source = DOMAINES.get(engagee);
        Domaine cible = DOMAINES.get(visee);
        return source != null && cible != null && GELE.get(source).contains(cible);
    }

    /**
     * Ce qui empêche une décision directe (appliquée aujourd'hui ou programmée)
     * pour cette opération : tout ce qui est engagé compte.
     */
    public Optional<String> pourDecision(Integer employeId, String operation) {
        return premier(employeId, operation, null, true);
    }

    /**
     * Ce qui empêche une demande pour cette opération : documentId est null pour une
     * nouvelle demande (tout compte), ou la demande elle-même à sa réponse et à son
     * application (seuls comptent les demandes plus anciennes et les décisions programmées).
     */
    public Optional<String> pourDemande(Integer employeId, String operation, Long documentId) {
        return premier(employeId, operation, documentId, false);
    }

    /**
     * L'état de chaque opération pour l'agent : sa propre demande ouverte ou décision
     * programmée (engagement), et ce qui la gèle (gel : opération, nature, référence,
     * date d'effet, raison), ou null. La même règle que les refus de l'API.
     */
    public List<Map<String, Object>> etats(Integer employeId) {
        List<Engagement> engagees = engagements(employeId);
        return OPERATIONS.stream().map(operation -> {
            Map<String, Object> etat = new LinkedHashMap<>();
            etat.put("operation", operation);
            Engagement propre = engagees.stream()
                    .filter(engagement -> memeOperation(engagement.operation(), operation))
                    .findFirst().orElse(null);
            etat.put("engagement", propre == null ? null : decrire(propre));
            // Ce qui la gèle, selon la même règle que les refus : une opération déjà engagée
            // n'est gelée que par ce qui a été engagé avant elle.
            etat.put("gel", bloquant(engagees, operation, propre).stream()
                    .filter(engagement -> !memeOperation(engagement.operation(), operation))
                    .findFirst()
                    .map(engagement -> {
                        Map<String, Object> gel = decrire(engagement);
                        gel.put("raison", raisonCroisee(engagement));
                        return gel;
                    })
                    .orElse(null));
            return etat;
        }).toList();
    }

    /**
     * La règle elle-même, tirée des tables : pour chaque opération, son domaine et les
     * opérations qu'elle gèle tant qu'elle est engagée (elle-même comprise, sauf le congé).
     */
    public static List<Map<String, Object>> regles() {
        return OPERATIONS.stream().map(operation -> {
            Map<String, Object> regle = new LinkedHashMap<>();
            regle.put("operation", operation);
            regle.put("domaine", DOMAINES.get(operation));
            regle.put("gele", OPERATIONS.stream().filter(visee -> gele(operation, visee)).toList());
            return regle;
        }).toList();
    }

    private Optional<String> premier(Integer employeId, String operation, Long documentId, boolean decision) {
        if (employeId == null || !DOMAINES.containsKey(operation)) {
            return Optional.empty();
        }
        Engagement propre = documentId == null ? null
                : new Engagement("DEMANDE", documentId, operation, null, null, null);
        return bloquant(engagements(employeId), operation, propre).stream().findFirst()
                .map(engagement -> memeOperation(engagement.operation(), operation)
                        ? raisonMemeOperation(engagement, decision)
                        : raisonCroisee(engagement));
    }

    /**
     * Les engagements qui gèlent l'opération, dans l'ordre. propre est ce qui la porte
     * déjà (sa demande ou sa décision programmée), ou null pour une nouvelle action : la plus
     * ancienne vaut, et une décision programmée l'emporte sur une demande.
     */
    private static List<Engagement> bloquant(List<Engagement> engagees, String operation, Engagement propre) {
        return engagees.stream()
                .filter(engagement -> propre == null || !plusRecentOuEgal(engagement, propre))
                .filter(engagement -> gele(engagement.operation(), operation))
                .toList();
    }

    /** Vrai si l'engagement ne compte pas contre propre : lui-même, ou engagé après lui. */
    private static boolean plusRecentOuEgal(Engagement engagement, Engagement propre) {
        if (propre.demande()) {
            return engagement.demande() && engagement.id() >= propre.id();
        }
        return engagement.demande() || engagement.id() >= propre.id();
    }

    private List<Engagement> engagements(Integer employeId) {
        return repository.deLAgent(employeId).stream()
                .filter(ligne -> DOMAINES.containsKey(String.valueOf(ligne.get("operation"))))
                .map(ligne -> new Engagement(
                        String.valueOf(ligne.get("nature")),
                        ((Number) ligne.get("id")).longValue(),
                        String.valueOf(ligne.get("operation")),
                        ligne.get("reference") == null ? null : String.valueOf(ligne.get("reference")),
                        String.valueOf(ligne.get("statut")),
                        date(ligne.get("date_effet"))))
                .toList();
    }

    /** Retraite et autre départ sont une même fin de carrière : une seule à la fois. */
    private static boolean memeOperation(String engagee, String visee) {
        return engagee.equals(visee)
                || DOMAINES.get(engagee) == Domaine.FIN_DE_CARRIERE && DOMAINES.get(visee) == Domaine.FIN_DE_CARRIERE;
    }

    /** La même opération se poursuit par ce qui est déjà engagé, jamais en double. */
    private static String raisonMemeOperation(Engagement engagement, boolean decision) {
        if (engagement.demande()) {
            if (!decision) {
                return "La demande " + engagement.reference()
                        + " est déjà en cours pour cette opération : traitez-la ou annulez-la.";
            }
            boolean acceptee = "ACCEPTE".equals(engagement.statut());
            return "La demande " + engagement.reference()
                    + (acceptee ? " est acceptée pour cette opération : appliquez-la."
                                : " attend sa réponse pour cette opération : saisissez la réponse signée, puis appliquez-la.")
                    + " Si elle ne vaut plus, annulez-la d'abord.";
        }
        String libelle = DECISIONS.getOrDefault(engagement.operation(), "Une décision");
        return libelle + " de cet agent est déjà " + accord(engagement.operation(), "programmé")
                + jour(engagement) + " : annulez cette décision programmée avant d'en enregistrer une autre.";
    }

    /** Une autre opération engagée gèle celle-ci : laquelle, pourquoi, et comment la libérer. */
    private static String raisonCroisee(Engagement engagement) {
        boolean fin = DOMAINES.get(engagement.operation()) == Domaine.FIN_DE_CARRIERE;
        String effet = fin ? "met fin à sa carrière et gèle toute autre opération"
                : DOMAINES.get(engagement.operation()) == Domaine.GRADE ? "change aussi son grade et gèle cette opération"
                : "change aussi son affectation et gèle cette opération";
        if (engagement.demande()) {
            return "La demande " + NOMS.get(engagement.operation()) + " " + engagement.reference()
                    + " est en cours pour cet agent : elle " + effet + ". Traitez-la ou annulez-la d'abord.";
        }
        return DECISIONS.getOrDefault(engagement.operation(), "Une décision") + " de cet agent est "
                + accord(engagement.operation(), "programmé") + jour(engagement) + " : "
                + (FEMININS.contains(engagement.operation()) ? "elle " : "il ") + effet
                + ". Attendez qu'" + (FEMININS.contains(engagement.operation()) ? "elle" : "il")
                + " s'applique ou annulez la décision programmée d'abord.";
    }

    private static Map<String, Object> decrire(Engagement engagement) {
        Map<String, Object> description = new LinkedHashMap<>();
        description.put("operation", engagement.operation());
        description.put("nature", engagement.nature());
        description.put("id", engagement.id());
        description.put("reference", engagement.reference());
        description.put("statut", engagement.statut());
        description.put("dateEffet", engagement.dateEffet());
        return description;
    }

    private static String jour(Engagement engagement) {
        return engagement.dateEffet() == null ? "" : " au " + engagement.dateEffet().format(JOUR);
    }

    /** « programmé » ou « programmée », selon le genre de l'opération. */
    static String accord(String operation, String participe) {
        return FEMININS.contains(operation) ? participe + "e" : participe;
    }

    private static LocalDate date(Object valeur) {
        if (valeur instanceof java.sql.Date sql) {
            return sql.toLocalDate();
        }
        return valeur instanceof LocalDate jour ? jour : null;
    }
}
