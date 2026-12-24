package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.exception.AccesRefuseException;
import com.assistantrh.assistant_rh_api.repository.AffectationRepository;
import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class AffectationService {

    /** Les brouillons d'e-mail à l'agent (facultatif : absent dans les tests unitaires). */
    private MessageAgentService messages;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setMessages(MessageAgentService messages) {
        this.messages = messages;
    }

    /** Les plans de relève (facultatif : absent dans les tests unitaires). */
    private com.assistantrh.assistant_rh_api.repository.PlanReleveRepository plansReleve;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setPlansReleve(com.assistantrh.assistant_rh_api.repository.PlanReleveRepository plansReleve) {
        this.plansReleve = plansReleve;
    }

    /** Les notifications (facultatif : absent dans les tests unitaires qui n'en ont pas besoin). */
    private com.assistantrh.assistant_rh_api.repository.NotificationRepository notifications;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setNotifications(com.assistantrh.assistant_rh_api.repository.NotificationRepository notifications) {
        this.notifications = notifications;
    }

    private final AffectationRepository affectationRepository;
    private final EmployeRepository employeRepository;
    private final ActiviteService activiteService;
    private final PosteService posteService;
    private final ServiceService serviceService;
    private final UtilisateurService utilisateurService;

    public AffectationService(
            AffectationRepository affectationRepository,
            EmployeRepository employeRepository,
            ActiviteService activiteService,
            PosteService posteService,
            ServiceService serviceService,
            UtilisateurService utilisateurService
    ) {
        this.affectationRepository = affectationRepository;
        this.employeRepository = employeRepository;
        this.activiteService = activiteService;
        this.posteService = posteService;
        this.serviceService = serviceService;
        this.utilisateurService = utilisateurService;
    }

    /**
     * Modifie l'affectation courante d'un agent.
     *
     * L'ancienne affectation est clôturée et une nouvelle
     * affectation est créée dans la table affectation.
     */
    @Transactional
    public void modifierAffectation(
            Integer employeId,
            Integer acteurId,
            Integer posteId,
            Integer serviceId,
            LocalDate dateEffet,
            String referenceActe,
            String observation
    ) {

        validateIds(
                employeId,
                acteurId,
                posteId,
                serviceId
        );

        validateDateEffet(dateEffet);

        if (!employeRepository.verrouillerPourAffectation(employeId)) {
            throw new IllegalArgumentException(
                    "L'agent demandé n'existe pas."
            );
        }

        Map<String, Object> employe =
                employeRepository.findById(employeId)
                        .orElseThrow(
                                () -> new IllegalArgumentException(
                                        "L'agent demandé n'existe pas."
                                )
                        );

        Map<String, Object> service =
                serviceService.getServiceById(
                        Long.valueOf(serviceId)
                );

        if (service == null) {
            throw new IllegalArgumentException(
                    "Le service demandé n'existe pas."
            );
        }

        Map<String, Object> poste =
                posteService.getPosteById(
                        Long.valueOf(posteId)
                );

        if (poste == null) {
            throw new IllegalArgumentException(
                    "Le poste demandé n'existe pas."
            );
        }

        // Les mêmes règles qu'une demande de mutation vérifie dès sa création.
        empechementMutation(employeId, posteId, serviceId, dateEffet)
                .ifPresent(raison -> {
                    throw new IllegalArgumentException(raison);
                });

        Map<String, Object> affectationActuelle =
                affectationRepository.findActiveByEmployeId(
                        employeId
                );

        Integer ancienneAffectationId =
                toInteger(
                        affectationActuelle.get("id")
                );

        Date sqlDateEffet =
                Date.valueOf(dateEffet);

        /*
         * 1. Clôture de l'ancienne affectation.
         */
        int fermeture =
                affectationRepository.fermerAffectation(
                        ancienneAffectationId,
                        Date.valueOf(dateEffet.minusDays(1))
                );

        if (fermeture != 1) {
            throw new IllegalStateException(
                    "L'affectation actuelle n'a pas pu être clôturée."
            );
        }

        /*
         * 2. Création de la nouvelle affectation.
         */
        int creation =
                affectationRepository.creer(
                        employeId,
                        posteId,
                        serviceId,
                        sqlDateEffet,
                        normalize(referenceActe),
                        normalize(observation)
                );

        if (creation != 1) {
            throw new IllegalStateException(
                    "La nouvelle affectation n'a pas pu être créée."
            );
        }

        String ancienPoste =
                String.valueOf(
                        affectationActuelle.get("poste")
                );

        String ancienService =
                String.valueOf(
                        affectationActuelle.get("service")
                );

        String nouveauPoste =
                String.valueOf(
                        poste.get("intitule")
                );

        String nouveauService =
                String.valueOf(
                        service.get("nom")
                );

        activiteService.enregistrer(
                acteurId,
                employeId,
                "MODIFICATION_AFFECTATION",
                "Modification de l'affectation de l'agent "
                        + employe.get("matricule")
                        + " : "
                        + ancienPoste
                        + " / "
                        + ancienService
                        + " -> "
                        + nouveauPoste
                        + " / "
                        + nouveauService
        );
        // Les comptes SYGPERS sont réservés au Service du Personnel : qui le quitte perd le sien.
        utilisateurService.fermerCompteHorsServiceDuPersonnel(employeId).ifPresent(email ->
                activiteService.enregistrer(acteurId, employeId, "MODIFICATION",
                        "Fermeture du compte SYGPERS " + email + " : l'agent " + employe.get("matricule")
                                + " ne fait plus partie du Service du Personnel."));
        // L'agent prend le poste pour lequel il était pressenti : la relève est pourvue.
        if (plansReleve != null && plansReleve.cloreSiPourvu(posteId, employeId)) {
            activiteService.enregistrer(
                    acteurId,
                    employeId,
                    "VALIDATION",
                    "Poste attribué : l'agent " + employe.get("matricule")
                            + " prend le poste " + nouveauPoste + " / " + nouveauService
                            + " pour lequel il avait été choisi."
            );
        }
        if (messages != null) {
            messages.mutationEnregistree(employeId, dateEffet);
        }
    }

    /**
     * Ce qui empêche, aujourd'hui, de muter l'agent vers ce poste et ce service
     * à cette date : rien si la mutation est possible.
     * Une seule source pour la mutation directe et pour une demande de mutation,
     * de sa création à son application.
     */
    public Optional<String> empechementMutation(
            Integer employeId,
            Integer posteId,
            Integer serviceId,
            LocalDate dateEffet
    ) {
        Map<String, Object> actuelle = affectationRepository.findActiveByEmployeId(employeId);
        if (actuelle == null) {
            return Optional.of("L'agent n'a pas d'affectation en cours à modifier.");
        }
        Map<String, Object> poste = posteService.getPosteById(Long.valueOf(posteId));
        if (poste == null) {
            return Optional.of("Le poste demandé n'existe pas.");
        }
        Object posteServiceId = poste.get("service_id");
        if (posteServiceId == null || Integer.parseInt(posteServiceId.toString()) != serviceId) {
            return Optional.of("Le poste sélectionné n'appartient pas au service sélectionné.");
        }
        Optional<String> direction = affectationRepository.empechementDirectionAgent(employeId, posteId);
        if (direction.isPresent()) {
            return direction;
        }
        Optional<String> montee = empechementNiveau(employeId, posteId, String.valueOf(poste.get("intitule")));
        if (montee.isPresent()) {
            return montee;
        }
        LocalDate debutActuel = toLocalDate(actuelle.get("date_debut"));
        if (dateEffet != null && debutActuel != null && !dateEffet.isAfter(debutActuel)) {
            return Optional.of("La date d'effet doit être postérieure au début de l'affectation actuelle (le "
                    + debutActuel.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ").");
        }
        if (posteId.equals(toInteger(actuelle.get("poste_id")))
                && serviceId.equals(toInteger(actuelle.get("service_id")))) {
            return Optional.of("L'agent occupe déjà ce poste dans ce service : rien ne changerait.");
        }
        try {
            // Un poste complet à la date d'effet n'accueille personne de plus (l'agent lui-même
            // n'est pas compté) ; un titulaire dont le départ est annoncé avant libère sa place.
            affectationRepository.verifierPlaceLibreAu(posteId, employeId, dateEffet);
        } catch (IllegalArgumentException complet) {
            return Optional.of(complet.getMessage());
        }
        return Optional.empty();
    }

    /** Le poste actuel de l'agent, ou null. */
    public Integer posteActuel(Integer employeId) {
        Map<String, Object> actuelle = affectationRepository.findActiveByEmployeId(employeId);
        return actuelle == null ? null : toInteger(actuelle.get("poste_id"));
    }

    /**
     * Ce qui empêche d'annuler le départ décidé de cet agent (retraite, départ, ou mutation
     * vers « posteVise ») : un agent attendu sur son poste compte sur la place qu'il libère.
     * Vide si rien ne l'empêche, ou si le manque de place existait déjà sans cette annulation.
     */
    public Optional<String> empechementAnnulationDepart(Integer employeId, Integer posteVise) {
        Integer poste = posteActuel(employeId);
        if (poste == null || poste.equals(posteVise)) {
            return Optional.empty();
        }
        Map<String, Object> occupation = affectationRepository.occupationPoste(poste, null);
        int places = ((Number) occupation.get("places")).intValue();
        if (affectationRepository.placeManquante(poste, places, null).isPresent()) {
            return Optional.empty();
        }
        return affectationRepository.placeManquante(poste, places, employeId)
                .map(manque -> manque.arrivee().agent() + " est attendu sur le poste « " + occupation.get("intitule")
                        + " »" + leJour(manque.arrivee().jour()) + " et compte sur la place que libère ce départ : "
                        + "annulez d'abord son arrivée.");
    }

    /** Le refus d'une montée de plus d'un niveau vers ce poste ; vide sinon. */
    public Optional<String> empechementNiveau(Integer employeId, Integer posteId, String intitule) {
        return NiveauPoste.empechementMontee(affectationRepository.niveauDuPoste(posteActuel(employeId)),
                affectationRepository.niveauDuPoste(posteId), intitule);
    }

    /** L'avertissement si l'agent descendrait de niveau en prenant ce poste ; vide sinon. */
    public Optional<String> avertissementDescente(Integer employeId, Integer posteId) {
        return descente(employeId, posteId, null, false);
    }

    /** La même descente, une fois la mutation décidée pour cette date d'effet. */
    public Optional<String> annonceDescente(Integer employeId, Integer posteId, LocalDate effet) {
        return descente(employeId, posteId, effet, true);
    }

    private Optional<String> descente(Integer employeId, Integer posteId, LocalDate effet, boolean decidee) {
        if (employeId == null || posteId == null) {
            return Optional.empty();
        }
        Map<String, Object> poste = posteService.getPosteById(Long.valueOf(posteId));
        if (poste == null) {
            return Optional.empty();
        }
        String agent = affectationRepository.nomAgent(employeId);
        int actuel = affectationRepository.niveauDuPoste(posteActuel(employeId));
        int vise = affectationRepository.niveauDuPoste(posteId);
        String intitule = String.valueOf(poste.get("intitule"));
        return decidee ? NiveauPoste.annonceDescente(agent, actuel, vise, intitule, effet)
                : NiveauPoste.avertissementDescente(agent, actuel, vise, intitule);
    }

    /** Prévient le chef du Service du Personnel d'une descente de niveau décidée ou demandée. */
    public void notifierDescente(Integer employeId, Integer acteurId, Integer posteId, String avertissement) {
        if (notifications != null) {
            notifications.notifierAvertissement(employeId, acteurId, "Descente de niveau", avertissement,
                    "descente:" + employeId + ":" + posteId + ":" + LocalDate.now());
        }
    }

    /** « le 15/01/2027 », précédé d'une espace ; rien sans date. */
    public static String leJour(LocalDate jour) {
        return jour == null ? "" : " le " + jour.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    /**
     * Un échange de postes : les mutations croisées s'appliquent ensemble, dans la
     * transaction de l'appelant. Pendant l'action, la place d'un agent qui part dans
     * l'échange compte comme libre ; après, aucun poste visé ne doit être en surnombre.
     */
    /** Exécute l'action comme pendant un échange entre ces agents : leurs places comptent comme libres. */
    public void pendantUnEchange(java.util.Set<Integer> agents, Runnable action) {
        affectationRepository.pendantUnEchange(agents, action);
    }

    public void appliquerEchange(java.util.Set<Integer> agents, java.util.Set<Integer> postesVises, Runnable action) {
        affectationRepository.pendantUnEchange(agents, action);
        postesVises.forEach(affectationRepository::verifierSansSurnombre);
    }

    public Map<String, Object> getAffectationActuelle(
            Integer employeId,
            Integer acteurId
    ) {
        if (employeId == null || employeId <= 0) {
            throw new IllegalArgumentException(
                    "L'identifiant de l'agent est invalide."
            );
        }
        verifierActeur(acteurId);

        return affectationRepository.findActiveByEmployeId(
                employeId
        );
    }

    public List<Map<String, Object>> getHistorique(
            Integer employeId,
            Integer acteurId
    ) {
        if (employeId == null || employeId <= 0) {
            throw new IllegalArgumentException(
                    "L'identifiant de l'agent est invalide."
            );
        }
        verifierActeur(acteurId);

        return affectationRepository.findByEmployeId(
                employeId
        );
    }

    private void validateIds(
            Integer employeId,
            Integer acteurId,
            Integer posteId,
            Integer serviceId
    ) {

        if (employeId == null || employeId <= 0) {
            throw new IllegalArgumentException(
                    "L'identifiant de l'agent est obligatoire."
            );
        }

        if (acteurId == null || acteurId <= 0) {
            throw new IllegalArgumentException(
                    "L'identifiant de l'acteur est obligatoire."
            );
        }

        verifierActeur(acteurId);

        if (posteId == null || posteId <= 0) {
            throw new IllegalArgumentException(
                    "Le poste est obligatoire."
            );
        }

        if (serviceId == null || serviceId <= 0) {
            throw new IllegalArgumentException(
                    "Le service est obligatoire."
            );
        }
    }

    private void verifierActeur(Integer acteurId) {
        if (acteurId == null || acteurId <= 0
                || !utilisateurService.estAgentSpersActif(acteurId)) {
            throw new AccesRefuseException(
                    "L'acteur n'est pas autorisé à effectuer cette opération dans SYGPERS."
            );
        }
    }

    private void validateDateEffet(
            LocalDate dateEffet
    ) {

        if (dateEffet == null) {
            throw new IllegalArgumentException(
                    "La date d'effet est obligatoire."
            );
        }
        if (dateEffet.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException(
                    "La date d'effet ne peut pas être future."
            );
        }
    }

    private String normalize(
            String value
    ) {

        if (value == null) {
            return null;
        }

        String normalized =
                value.trim();

        return normalized.isEmpty()
                ? null
                : normalized;
    }

    private Integer toInteger(
            Object value
    ) {

        if (value == null) {
            return null;
        }

        if (value instanceof Number number) {
            return number.intValue();
        }

        return Integer.parseInt(
                value.toString()
        );
    }

    private LocalDate toLocalDate(
            Object value
    ) {

        if (value == null) {
            return null;
        }

        if (value instanceof java.sql.Date date) {
            return date.toLocalDate();
        }

        if (value instanceof java.sql.Timestamp timestamp) {
            return timestamp.toLocalDateTime().toLocalDate();
        }

        if (value instanceof java.time.LocalDate localDate) {
            return localDate;
        }

        if (value instanceof java.time.LocalDateTime localDateTime) {
            return localDateTime.toLocalDate();
        }

        return LocalDate.parse(
                value.toString()
        );
    }
}