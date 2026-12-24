package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.exception.AccesRefuseException;
import com.assistantrh.assistant_rh_api.repository.DecisionProgrammeeRepository;
import com.assistantrh.assistant_rh_api.repository.DepartRepository;
import com.assistantrh.assistant_rh_api.repository.DocumentRhRepository;
import com.assistantrh.assistant_rh_api.repository.RetraiteRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.ArrayList;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Une décision de carrière prend effet aujourd'hui ou plus tard, jamais dans le
 * passé. Le jour même, elle s'applique tout de suite ; à une date à venir, elle
 * est programmée : vérifiée pour ce jour-là, rappelée au Service du Personnel un
 * mois puis une semaine avant, et appliquée automatiquement le jour de son effet.
 *
 * Seuls les départs qui constatent un fait (décès, démission, fin de contrat)
 * peuvent porter une date passée : le fait a déjà eu lieu.
 */
@Service
public class DecisionProgrammeeService {

    private static final Logger LOG = LoggerFactory.getLogger(DecisionProgrammeeService.class);
    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** Départs qui constatent un fait : leur date peut être passée (un décès ne se programme pas). */
    public static final Set<String> DEPARTS_CONSTATES = Set.of("DECES", "DEMISSION", "FIN_CONTRAT");

    private static final Map<String, String> LIBELLES = ConcurrenceOperations.DECISIONS;

    private static String accord(String typeCode, String participe) {
        return ConcurrenceOperations.accord(typeCode, participe);
    }

    private RetrogradationService retrogradationService;

    /** La rétrogradation (facultative : absente dans les tests unitaires qui n'en ont pas besoin). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRetrogradationService(RetrogradationService retrogradationService) {
        this.retrogradationService = retrogradationService;
    }

    private final DecisionProgrammeeRepository repository;
    private final UtilisateurRepository utilisateurRepository;
    private final DocumentRhRepository documentRhRepository;
    private final RetraiteRepository retraiteRepository;
    private final DepartRepository departRepository;
    private final ActiviteService activiteService;
    private final AvancementService avancementService;
    private final TitularisationService titularisationService;
    private final ReclassementService reclassementService;
    private final AffectationService affectationService;
    private final RetraiteService retraiteService;
    private final DepartService departService;
    private final DocumentCycleService documentCycleService;
    private final ConcurrenceOperations concurrence;
    private final TransactionTemplate transaction;
    private final ZoneId zone;

    public DecisionProgrammeeService(
            DecisionProgrammeeRepository repository,
            UtilisateurRepository utilisateurRepository,
            DocumentRhRepository documentRhRepository,
            RetraiteRepository retraiteRepository,
            DepartRepository departRepository,
            ActiviteService activiteService,
            AvancementService avancementService,
            TitularisationService titularisationService,
            ReclassementService reclassementService,
            AffectationService affectationService,
            RetraiteService retraiteService,
            DepartService departService,
            DocumentCycleService documentCycleService,
            ConcurrenceOperations concurrence,
            PlatformTransactionManager transactionManager,
            @org.springframework.beans.factory.annotation.Value("${notifications.zone:Indian/Antananarivo}") String zone
    ) {
        this.repository = repository;
        this.utilisateurRepository = utilisateurRepository;
        this.documentRhRepository = documentRhRepository;
        this.retraiteRepository = retraiteRepository;
        this.departRepository = departRepository;
        this.activiteService = activiteService;
        this.avancementService = avancementService;
        this.titularisationService = titularisationService;
        this.reclassementService = reclassementService;
        this.affectationService = affectationService;
        this.retraiteService = retraiteService;
        this.departService = departService;
        this.documentCycleService = documentCycleService;
        this.concurrence = concurrence;
        this.transaction = new TransactionTemplate(transactionManager);
        this.zone = ZoneId.of(zone);
    }

    /** Aujourd'hui, à Madagascar. */
    public LocalDate aujourdhui() {
        return LocalDate.now(zone);
    }

    // ---------------------------------------------------------------- décider

    /**
     * Une décision directe : appliquée tout de suite si elle prend effet
     * aujourd'hui, programmée si elle prend effet plus tard, refusée si sa date
     * est passée.
     */
    public Map<String, Object> decider(String typeCode, Integer employeId, Integer acteurId, LocalDate dateEffet,
                                       String referenceActe, Map<String, Object> donnees,
                                       Supplier<Map<String, Object>> appliquerAujourdhui) {
        LocalDate jour = aujourdhui();
        LocalDate effet = dateEffet == null ? jour : dateEffet;
        if (effet.isBefore(jour)) {
            throw new IllegalArgumentException("La date d'effet ne peut pas être passée : choisissez aujourd'hui"
                    + " ou une date à venir (la décision s'appliquera ce jour-là).");
        }
        verifierActeur(acteurId);
        if (employeId == null || employeId <= 0) {
            throw new IllegalArgumentException("L'identifiant de l'agent est invalide.");
        }
        // Une opération déjà engagée (demande ouverte, décision programmée) la gèle ou la porte déjà.
        concurrence.pourDecision(employeId, typeCode).ifPresent(raison -> {
            throw new IllegalArgumentException(raison);
        });
        if (!effet.isAfter(jour)) {
            return appliquerAujourdhui.get();
        }
        empechement(typeCode, employeId, effet, donnees).ifPresent(raison -> {
            throw new IllegalArgumentException(raison);
        });
        long id = repository.inserer(typeCode, employeId, effet, referenceActe, donnees, acteurId);
        activiteService.enregistrer(acteurId, employeId, "MODIFICATION",
                LIBELLES.get(typeCode) + " " + accord(typeCode, "programmé") + " au " + effet.format(JOUR)
                        + " — " + referenceActe);
        Map<String, Object> resultat = new LinkedHashMap<>();
        resultat.put("employeId", employeId);
        resultat.put("programmee", true);
        resultat.put("decisionId", id);
        resultat.put("dateEffet", effet);
        resultat.put("message", LIBELLES.get(typeCode) + " est " + accord(typeCode, "programmé") + " au "
                + effet.format(JOUR) + " : la décision s'appliquera automatiquement ce jour-là.");
        return resultat;
    }

    /**
     * Un départ hors retraite. Un départ qui constate un fait (décès, démission,
     * fin de contrat) peut porter une date passée ; un décès ne peut pas être
     * futur. Les autres (détachement, disponibilité, licenciement) sont des
     * décisions : aujourd'hui ou plus tard.
     */
    public Map<String, Object> deciderDepart(Integer employeId, Integer acteurId, LocalDate dateDepart, String motif,
                                             String signataire, String observation) {
        String code = motif == null ? "" : motif.trim().toUpperCase(java.util.Locale.ROOT);
        if ("RETRAITE".equals(code)) {
            throw new IllegalArgumentException("Un départ à la retraite s'enregistre par le bouton Retraite de la"
                    + " carrière, ou par une demande de retraite.");
        }
        if (!DepartService.MOTIFS.contains(code)) {
            throw new IllegalArgumentException("Choisissez le motif du départ.");
        }
        if (dateDepart == null) {
            throw new IllegalArgumentException("La date de départ est obligatoire.");
        }
        LocalDate jour = aujourdhui();
        if ("DECES".equals(code) && dateDepart.isAfter(jour)) {
            throw new IllegalArgumentException("Un décès se constate : sa date ne peut pas être future.");
        }
        if (DEPARTS_CONSTATES.contains(code) && dateDepart.isBefore(jour)) {
            concurrence.pourDecision(employeId, "DEPART").ifPresent(raison -> {
                throw new IllegalArgumentException(raison);
            });
            return departService.enregistrer(employeId, acteurId, dateDepart, code, signataire, observation);
        }
        String reference = DecisionSignee.texte(signataire);
        Map<String, Object> donnees = new LinkedHashMap<>();
        donnees.put("motif", code);
        donnees.put("observation", observation);
        return decider("DEPART", employeId, acteurId, dateDepart, reference, donnees,
                () -> departService.enregistrerDecision(employeId, acteurId, jour, code, reference, observation));
    }

    /** Ce qui empêche cette décision de prendre effet à cette date (vérifié avant de la programmer). */
    Optional<String> empechement(String typeCode, Integer employeId, LocalDate effet, Map<String, Object> donnees) {
        Optional<LocalDate> retraite = retraiteRepository.dateRetraite(employeId);
        if (retraite.isPresent()) {
            return Optional.of("L'agent est parti à la retraite le " + retraite.get().format(JOUR) + ".");
        }
        if (retraiteRepository.departHorsRetraite(employeId).isPresent()) {
            return Optional.of("L'agent a déjà quitté le service.");
        }
        return switch (typeCode) {
            case "AVANCEMENT" -> avancementService.empechementAu(employeId, effet);
            case "TITULARISATION" -> {
                Map<String, Object> analyse = titularisationService.analyser(employeId, effet);
                yield Boolean.TRUE.equals(analyse.get("possible"))
                        ? Optional.empty() : Optional.of(String.valueOf(analyse.get("raison")));
            }
            case "RECLASSEMENT" -> reclassementService.empechement(employeId);
            case "RETROGRADATION" -> retrogradationService == null
                    ? Optional.of("La rétrogradation n'est pas disponible.")
                    : retrogradationService.empechement(employeId, entier(donnees.get("echelonId")), effet);
            // La place est vérifiée à la date d'effet : un titulaire qui part avant la libère.
            case "MUTATION" -> donnees.get("posteId") == null || donnees.get("serviceId") == null
                    ? Optional.of("Choisissez le service et le poste de la nouvelle affectation.")
                    : affectationService.empechementMutation(employeId, entier(donnees.get("posteId")),
                            entier(donnees.get("serviceId")), effet);
            case "RETRAITE" -> documentRhRepository.dateRetraitePossible(employeId)
                    .map(possible -> effet.isBefore(possible)
                            ? "La durée de service exigée sera atteinte le " + possible.format(JOUR)
                                    + " : le départ ne peut pas la précéder."
                            : null)
                    .or(() -> Optional.of("La date d'embauche de l'agent ou la durée de service exigée"
                            + " n'est pas renseignée."));
            case "DEPART" -> departRepository.departDe(employeId).isPresent()
                    ? Optional.of("Le départ de cet agent est déjà enregistré.")
                    : Optional.empty();
            default -> Optional.of("Opération inconnue : " + typeCode + ".");
        };
    }

    // ---------------------------------------------------------------- consulter, annuler

    public List<Map<String, Object>> pourAgent(Integer employeId) {
        return repository.pourAgent(employeId);
    }

    /** Les décisions encore programmées, d'un agent ou de tous, dans une période facultative. */
    public List<Map<String, Object>> programmees(Integer employeId, LocalDate du, LocalDate au) {
        if (du != null && au != null && au.isBefore(du)) {
            throw new IllegalArgumentException("La fin de la période précède son début.");
        }
        return repository.programmees(employeId, du, au);
    }

    /** Annule une décision encore programmée : elle ne s'appliquera pas. */
    public Map<String, Object> annuler(long id, Integer acteurId, String motif) {
        verifierActeur(acteurId);
        Map<String, Object> decision = repository.trouver(id)
                .orElseThrow(() -> new IllegalArgumentException("Décision programmée introuvable."));
        String raison = motif == null || motif.isBlank() ? null : motif.trim();
        if (raison != null && raison.length() > 1000) {
            throw new IllegalArgumentException("Le motif ne doit pas dépasser 1000 caractères.");
        }
        Integer agent = entier(decision.get("employe_id"));
        String nature = String.valueOf(decision.get("type_code"));
        if ("PROGRAMMEE".equals(decision.get("statut")) && List.of("RETRAITE", "DEPART", "MUTATION").contains(nature)) {
            Integer posteVise = "MUTATION".equals(nature) ? entier(donnees(decision).get("posteId")) : null;
            affectationService.empechementAnnulationDepart(agent, posteVise).ifPresent(raisonRefus -> {
                throw new IllegalArgumentException(raisonRefus);
            });
        }
        if (!repository.cloturer(id, "ANNULEE", raison, acteurId)) {
            throw new IllegalArgumentException("Cette décision n'est plus programmée : elle ne peut plus être annulée.");
        }
        Integer employeId = ((Number) decision.get("employe_id")).intValue();
        String type = String.valueOf(decision.get("type_code"));
        activiteService.enregistrer(acteurId, employeId, "MODIFICATION",
                LIBELLES.get(type) + " " + accord(type, "programmé") + " au " + jourDe(decision.get("date_effet"))
                        + " : décision annulée" + (raison == null ? "" : " (" + raison + ")"));
        return Map.of("id", id, "message", "Décision programmée annulée.");
    }

    // ---------------------------------------------------------------- échéances

    /** Au démarrage : rattrape les décisions dont le jour est passé pendant l'arrêt du serveur. */
    @EventListener(ApplicationReadyEvent.class)
    public void auDemarrage() {
        traiterEcheances();
    }

    /** Chaque heure : applique ce qui arrive à échéance et envoie les rappels. */
    @Scheduled(cron = "${decisions.echeances.cron:0 5 * * * *}", zone = "${notifications.zone:Indian/Antananarivo}")
    public void traiterEcheances() {
        try {
            LocalDate jour = aujourdhui();
            appliquerEcheances(jour);
            repository.creerRappels(jour);
        } catch (RuntimeException erreur) {
            LOG.error("Traitement des décisions programmées interrompu", erreur);
        }
    }

    /** Applique les décisions programmées et les demandes acceptées dont le jour d'effet est arrivé. */
    public int appliquerEcheances(LocalDate jour) {
        // Décisions programmées et demandes acceptées, dans un seul ordre : les départs
        // (retraite, autre départ) libèrent leur poste d'abord, les mutations passent en
        // dernier, chacune par date d'effet, les décisions avant les demandes.
        List<Echeance> echeances = new ArrayList<>();
        repository.aEcheance(jour).forEach(decision -> echeances.add(new Echeance(true, decision)));
        repository.demandesAEcheance(jour).forEach(demande -> echeances.add(new Echeance(false, demande)));
        echeances.sort(java.util.Comparator.comparingInt(Echeance::rang)
                .thenComparing(Echeance::jour, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))
                .thenComparing(echeance -> echeance.decision() ? 0 : 1)
                .thenComparingLong(Echeance::id));

        int appliquees = 0;
        List<Echeance> mutations = new ArrayList<>();
        for (Echeance echeance : echeances) {
            if (echeance.rang() == RANG_MUTATION) {
                mutations.add(echeance);
                continue;
            }
            String erreur = tenter(echeance);
            if (erreur == null) {
                appliquees++;
            } else {
                signalerEchec(echeance, erreur);
            }
        }
        // Une mutation peut attendre la place qu'une autre libère le même jour (une chaîne
        // de relèves) : on recommence tant qu'une mutation de plus réussit.
        Map<Echeance, String> enAttente = new LinkedHashMap<>();
        mutations.forEach(mutation -> enAttente.put(mutation, null));
        boolean progres = true;
        while (progres && !enAttente.isEmpty()) {
            progres = false;
            for (Echeance mutation : new ArrayList<>(enAttente.keySet())) {
                String erreur = tenter(mutation);
                if (erreur == null) {
                    enAttente.remove(mutation);
                    appliquees++;
                    progres = true;
                } else {
                    enAttente.put(mutation, erreur);
                }
            }
            if (progres) {
                continue;
            }
            // Un échange de postes : des mutations bloquées dont chacune vise le poste que
            // quitte la suivante (A vers le poste de B, B vers celui de A…) s'appliquent ensemble.
            List<Echeance> boucle = boucle(enAttente.keySet());
            if (!boucle.isEmpty()) {
                String erreur = tenterEnsemble(boucle);
                if (erreur == null) {
                    boucle.forEach(enAttente::remove);
                    appliquees += boucle.size();
                    progres = true;
                } else {
                    boucle.forEach(mutation -> enAttente.put(mutation, "Échange de postes impossible : " + erreur));
                }
            }
        }
        enAttente.forEach(this::signalerEchec);
        return appliquees;
    }

    /** Le sort d'un échange de postes appliqué sur demande : fait, ou la raison de l'échec. */
    public record ResultatEchange(boolean applique, String raison) {
    }

    /**
     * Une demande de mutation acceptée qui ne peut pas s'appliquer seule (son poste est complet)
     * ferme peut-être un échange de postes dont toutes les mutations sont arrivées à leur date :
     * elles s'appliquent alors ensemble, aussitôt, sans attendre le passage de chaque heure.
     * Vide si la demande n'appartient à aucun échange prêt.
     */
    public Optional<ResultatEchange> appliquerEchangeDe(long documentId) {
        LocalDate jour = aujourdhui();
        List<Echeance> mutations = new ArrayList<>();
        repository.aEcheance(jour).forEach(decision -> mutations.add(new Echeance(true, decision)));
        repository.demandesAEcheance(jour).forEach(demande -> mutations.add(new Echeance(false, demande)));
        mutations.removeIf(echeance -> echeance.rang() != RANG_MUTATION);
        List<Echeance> boucle = boucle(mutations);
        while (!boucle.isEmpty()) {
            if (boucle.stream().anyMatch(echeance -> !echeance.decision() && echeance.id() == documentId)) {
                String erreur = tenterEnsemble(boucle);
                return Optional.of(erreur == null
                        ? new ResultatEchange(true, null)
                        : new ResultatEchange(false, "Échange de postes impossible : " + erreur));
            }
            mutations.removeAll(boucle);
            boucle = boucle(mutations);
        }
        return Optional.empty();
    }

    /** Une mutation en attente : l'agent, le poste qu'il quitte et celui qu'il vise. */
    private record Mouvement(Echeance echeance, Integer agent, Integer depart, Integer vise) {
    }

    /**
     * La première boucle d'échange parmi les mutations en attente (chacune vise le poste
     * que quitte la suivante, la dernière celui que quitte la première), ou une liste vide.
     */
    List<Echeance> boucle(java.util.Collection<Echeance> enAttente) {
        List<Mouvement> mouvements = new ArrayList<>();
        for (Echeance echeance : enAttente) {
            Integer agent = entier(echeance.ligne().get("employe_id"));
            Integer vise = echeance.decision()
                    ? entier(donnees(echeance.ligne()).get("posteId"))
                    : entier(echeance.ligne().get("poste_vise"));
            Integer depart = agent == null ? null : affectationService.posteActuel(agent);
            if (agent != null && vise != null && depart != null && !depart.equals(vise)) {
                mouvements.add(new Mouvement(echeance, agent, depart, vise));
            }
        }
        for (Mouvement premier : mouvements) {
            List<Mouvement> chemin = new ArrayList<>(List.of(premier));
            Mouvement courant = premier;
            while (chemin.size() <= mouvements.size()) {
                if (courant.vise().equals(premier.depart())) {
                    return chemin.stream().map(Mouvement::echeance).toList();
                }
                Integer posteVise = courant.vise();
                Mouvement suivant = mouvements.stream()
                        .filter(m -> m.depart().equals(posteVise) && !chemin.contains(m)
                                && chemin.stream().noneMatch(c -> c.agent().equals(m.agent())))
                        .findFirst().orElse(null);
                if (suivant == null) {
                    break;
                }
                chemin.add(suivant);
                courant = suivant;
            }
        }
        return List.of();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> donnees(Map<String, Object> ligne) {
        return ligne.get("donnees") instanceof Map<?, ?> carte ? (Map<String, Object>) carte : Map.of();
    }

    /** Applique toutes les mutations d'un échange, ou aucune ; null si c'est fait, sinon la raison. */
    private String tenterEnsemble(List<Echeance> boucle) {
        java.util.Set<Integer> agents = new java.util.HashSet<>();
        java.util.Set<Integer> postes = new java.util.HashSet<>();
        for (Echeance echeance : boucle) {
            agents.add(entier(echeance.ligne().get("employe_id")));
            postes.add(echeance.decision()
                    ? entier(donnees(echeance.ligne()).get("posteId"))
                    : entier(echeance.ligne().get("poste_vise")));
        }
        try {
            transaction.executeWithoutResult(statut -> affectationService.appliquerEchange(agents, postes, () -> {
                for (Echeance echeance : boucle) {
                    if (echeance.decision()) {
                        appliquer(echeance.ligne());
                        if (!repository.cloturer(echeance.id(), "APPLIQUEE", null, null)) {
                            throw new IllegalStateException("La décision a changé pendant son application.");
                        }
                    } else {
                        Object saisiePar = echeance.ligne().get("decision_saisie_par");
                        if (!(saisiePar instanceof Number acteur)) {
                            throw new IllegalArgumentException("La personne qui a saisi la réponse n'est pas connue.");
                        }
                        documentCycleService.appliquerDocument(echeance.id(), acteur.intValue());
                    }
                }
            }));
        } catch (RuntimeException erreur) {
            return raison(erreur);
        }
        boucle.stream().filter(Echeance::decision).forEach(echeance -> repository.notifierResultat(echeance.id(), true, null));
        return null;
    }

    private static final int RANG_MUTATION = 2;

    /** Une décision programmée ou une demande acceptée arrivée à son jour d'effet. */
    record Echeance(boolean decision, Map<String, Object> ligne) {
        long id() {
            return ((Number) ligne.get("id")).longValue();
        }

        int rang() {
            return switch (String.valueOf(ligne.get("type_code"))) {
                case "RETRAITE", "DEPART" -> 0;
                case "MUTATION" -> RANG_MUTATION;
                default -> 1;
            };
        }

        LocalDate jour() {
            Object valeur = ligne.get("date_effet");
            return valeur instanceof java.sql.Date sql ? sql.toLocalDate() : valeur instanceof LocalDate date ? date : null;
        }
    }

    /** Applique l'échéance ; null si c'est fait, sinon la raison (rien n'a changé). */
    private String tenter(Echeance echeance) {
        try {
            if (echeance.decision()) {
                transaction.executeWithoutResult(statut -> {
                    appliquer(echeance.ligne());
                    if (!repository.cloturer(echeance.id(), "APPLIQUEE", null, null)) {
                        throw new IllegalStateException("La décision a changé pendant son application.");
                    }
                });
                repository.notifierResultat(echeance.id(), true, null);
            } else {
                Object saisiePar = echeance.ligne().get("decision_saisie_par");
                if (!(saisiePar instanceof Number acteur)) {
                    throw new IllegalArgumentException("La personne qui a saisi la réponse n'est pas connue.");
                }
                documentCycleService.appliquerDocument(echeance.id(), acteur.intValue());
            }
            return null;
        } catch (RuntimeException erreur) {
            return raison(erreur);
        }
    }

    private void signalerEchec(Echeance echeance, String raison) {
        if (echeance.decision()) {
            repository.cloturer(echeance.id(), "ECHEC", raison, null);
            repository.notifierResultat(echeance.id(), false, raison);
        } else {
            repository.notifierDemandeNonAppliquee(echeance.id(), raison);
        }
    }

    /** Produit l'effet, au nom de qui a programmé la décision. */
    private void appliquer(Map<String, Object> decision) {
        Integer employeId = ((Number) decision.get("employe_id")).intValue();
        Integer acteurId = ((Number) decision.get("cree_par")).intValue();
        LocalDate effet = decision.get("date_effet") instanceof java.sql.Date sql
                ? sql.toLocalDate() : (LocalDate) decision.get("date_effet");
        String reference = String.valueOf(decision.get("reference_acte"));
        @SuppressWarnings("unchecked")
        Map<String, Object> donnees = (Map<String, Object>) decision.get("donnees");
        switch (String.valueOf(decision.get("type_code"))) {
            case "AVANCEMENT" -> avancementService.confirmer(employeId, acteurId, effet, reference);
            case "TITULARISATION" -> titularisationService.titulariser(employeId, acteurId, effet, reference);
            case "RECLASSEMENT" -> reclassementService.confirmer(employeId, acteurId, effet, reference);
            case "RETROGRADATION" -> retrogradationService.appliquer(employeId, acteurId,
                    entier(donnees.get("echelonId")), effet, reference, texte(donnees.get("motif")));
            case "MUTATION" -> affectationService.modifierAffectation(employeId, acteurId,
                    entier(donnees.get("posteId")), entier(donnees.get("serviceId")),
                    effet, reference, texte(donnees.get("observation")));
            case "RETRAITE" -> retraiteService.prendreRetraite(employeId, acteurId, effet, reference);
            case "DEPART" -> departService.enregistrerDecision(employeId, acteurId, effet,
                    texte(donnees.get("motif")), reference, texte(donnees.get("observation")));
            default -> throw new IllegalStateException("Opération inconnue.");
        }
    }

    // ---------------------------------------------------------------- outils

    private void verifierActeur(Integer acteurId) {
        if (acteurId == null || acteurId <= 0 || !utilisateurRepository.estAgentSpersActif(acteurId)) {
            throw new AccesRefuseException(
                    "L'acteur n'est pas un utilisateur actif autorisé du Service du Personnel.");
        }
    }

    private static String raison(RuntimeException erreur) {
        String message = erreur.getMessage();
        return message == null || message.isBlank() ? "Erreur inattendue." : message;
    }

    private static String jourDe(Object valeur) {
        if (valeur instanceof java.sql.Date sql) {
            return sql.toLocalDate().format(JOUR);
        }
        return valeur instanceof LocalDate date ? date.format(JOUR) : String.valueOf(valeur);
    }

    private static Integer entier(Object valeur) {
        if (valeur instanceof Number nombre) {
            return nombre.intValue();
        }
        return valeur == null || valeur.toString().isBlank() ? null : Integer.valueOf(valeur.toString());
    }

    private static String texte(Object valeur) {
        return valeur == null || valeur.toString().isBlank() ? null : valeur.toString();
    }
}
