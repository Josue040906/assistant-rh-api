package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.exception.AccesRefuseException;
import com.assistantrh.assistant_rh_api.repository.DocumentRhRepository;
import com.assistantrh.assistant_rh_api.repository.NotificationRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Cycle de vie d'une demande. Créée (CREE), elle produit la lettre qui est
 * signée et tamponnée hors de l'application ; la réponse reçue sur papier
 * s'enregistre ensuite : ACCEPTE ou REFUSE, avec son signataire et sa date. Une demande acceptée devient applicable à la date d'effet
 * que l'accord fixe (ce n'est pas un statut enregistré), puis APPLIQUE quand un
 * agent du Service du Personnel l'applique — son effet est produit dans la même
 * opération, par la même action que les boutons directs. Une demande créée ou
 * acceptée peut être ANNULE (une demande acceptée, avec son motif) ; appliquée,
 * refusée ou annulée, elle peut se ranger aux archives, sans perdre ce statut, et
 * en ressortir. Ce qui empêche une demande de
 * produire son effet est vérifié par DemandeApplicabiliteService, à chaque étape.
 */
@Service
public class DocumentCycleService {

    /** Les brouillons d'e-mail à l'agent (facultatif : absent dans les tests unitaires). */
    private MessageAgentService messages;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setMessages(MessageAgentService messages) {
        this.messages = messages;
    }
    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private ReclassementService reclassementService;

    /** Le reclassement, pour appliquer une demande de reclassement (facultatif dans les tests unitaires). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setReclassementService(ReclassementService reclassementService) {
        this.reclassementService = reclassementService;
    }

    private final DocumentRhRepository documentRhRepository;
    private final NotificationRepository notificationRepository;
    private final UtilisateurRepository utilisateurRepository;
    private final ActiviteService activiteService;
    private final DemandeApplicabiliteService applicabilite;
    private final AvancementService avancementService;
    private final AffectationService affectationService;
    private final RetraiteService retraiteService;
    private final CongeService congeService;
    private final TitularisationService titularisationService;

    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    /** Pour appliquer une demande dans sa propre transaction, juste après son accord. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setTransactionManager(org.springframework.transaction.PlatformTransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    public DocumentCycleService(
            DocumentRhRepository documentRhRepository,
            NotificationRepository notificationRepository,
            UtilisateurRepository utilisateurRepository,
            ActiviteService activiteService,
            DemandeApplicabiliteService applicabilite,
            AvancementService avancementService,
            AffectationService affectationService,
            RetraiteService retraiteService,
            CongeService congeService,
            TitularisationService titularisationService
    ) {
        this.documentRhRepository = documentRhRepository;
        this.notificationRepository = notificationRepository;
        this.utilisateurRepository = utilisateurRepository;
        this.activiteService = activiteService;
        this.applicabilite = applicabilite;
        this.avancementService = avancementService;
        this.affectationService = affectationService;
        this.retraiteService = retraiteService;
        this.congeService = congeService;
        this.titularisationService = titularisationService;
    }

    /**
     * La réponse reçue sur papier : la demande est acceptée ou refusée. Tout agent
     * actif du Service du Personnel la saisit ; l'application garde qui et quand.
     * Une acceptation peut fixer la date d'effet accordée (sinon, celle demandée).
     */
    @Transactional
    public void deciderDocument(Long id, Integer acteurId, boolean acceptee, String signataire,
                                LocalDate dateDecision, String motif, LocalDate dateEffet) {
        Map<String, Object> document = documentPourCycle(id);
        verifierPersonnel(acteurId);
        String signe = texte(signataire, 255);
        String raison = texte(motif, 2000);
        if (signe == null) {
            throw new IllegalArgumentException("Indiquez qui a signé la réponse.");
        }
        if (dateDecision == null || dateDecision.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("La date de la réponse est obligatoire et ne peut pas être future.");
        }
        if (!"CREE".equals(document.get("statut"))) {
            throw new IllegalArgumentException("La réponse d'une demande ne se saisit qu'une fois, tant qu'elle est créée.");
        }
        LocalDate dateDemande = date(document.get("date_document"));
        if (dateDemande != null && dateDecision.isBefore(dateDemande)) {
            throw new IllegalArgumentException("La réponse ne peut pas précéder la demande (du "
                    + dateDemande.format(JOUR) + ").");
        }
        if (acceptee && dateEffet != null && "CONGE".equals(document.get("type_code"))) {
            throw new IllegalArgumentException("Les dates d'un congé sont celles de la demande.");
        }
        // Une décision prend effet aujourd'hui ou plus tard : elle s'appliquera automatiquement ce jour-là.
        LocalDate effetRetenu = dateEffet != null ? dateEffet : date(document.get("date_effet"));
        if (acceptee && effetRetenu != null && effetRetenu.isBefore(LocalDate.now())) {
            if ("CONGE".equals(document.get("type_code"))) {
                // Les dates d'un congé ne se changent pas : l'accord arrive trop tard.
                throw new IllegalArgumentException("Le congé a commencé le " + effetRetenu.format(JOUR)
                        + " : l'accord se saisit au plus tard le premier jour du congé."
                        + " Saisissez un refus ou annulez la demande.");
            }
            throw new IllegalArgumentException(dateEffet != null
                    ? "La date d'effet accordée ne peut pas être passée : choisissez aujourd'hui ou une date à venir."
                    : "La date d'effet demandée (" + effetRetenu.format(JOUR) + ") est passée :"
                            + " indiquez une date d'effet accordée, aujourd'hui ou plus tard.");
        }
        if (acceptee) {
            // Entre la demande et la réponse, la situation de l'agent a pu changer.
            LocalDate effetAccorde = dateEffet != null ? dateEffet : date(document.get("date_effet"));
            // Une mutation d'un échange de postes : la place du partenaire, qui part dans
            // l'échange, compte comme libre (les deux mutations s'appliqueront ensemble).
            java.util.Set<Integer> partenaires = partenairesDEchange(document);
            @SuppressWarnings("unchecked")
            Optional<String>[] trouve = new Optional[] {Optional.empty()};
            Runnable verifier = () -> trouve[0] = empechement(document, effetAccorde);
            if (partenaires.isEmpty()) {
                verifier.run();
            } else {
                java.util.Set<Integer> partants = new java.util.HashSet<>(partenaires);
                partants.add(entier(document.get("employe_id")));
                affectationService.pendantUnEchange(partants, verifier);
            }
            trouve[0].ifPresent(obstacle -> {
                throw new IllegalArgumentException("Cette demande ne peut pas être acceptée : " + obstacle
                        + " Saisissez un refus ou annulez-la.");
            });
        }
        if (!documentRhRepository.enregistrerDecision(id, acceptee ? "ACCEPTE" : "REFUSE", signe,
                dateDecision, raison, acceptee ? dateEffet : null, acteurId)) {
            throw new IllegalArgumentException("La réponse d'une demande ne se saisit qu'une fois, tant qu'elle est créée.");
        }
        notificationRepository.notifierDecision(id, acteurId, acceptee);
        if (messages != null) {
            messages.decisionSurDemande(id, entier(document.get("employe_id")),
                    String.valueOf(document.get("objet")), String.valueOf(document.get("reference_document")),
                    acceptee, acceptee ? (dateEffet != null ? dateEffet : date(document.get("date_effet"))) : null,
                    raison);
        }
        journaliser(document, acteurId, acceptee ? "ACCEPTATION_DOCUMENT" : "REFUS_DOCUMENT",
                (acceptee ? "Acceptation de la demande " : "Refus de la demande ")
                        + "(signée par " + signe + ") : ");
    }

    /**
     * Un agent du Service du Personnel applique une demande acceptée, une fois
     * sa date d'effet atteinte : l'effet est produit (avancement, mutation,
     * retraite…), le chef et l'auteur sont notifiés et l'activité journalisée.
     * Si l'effet est impossible, rien ne change et la raison est donnée.
     */
    @Transactional
    public void appliquerDocument(Long id, Integer acteurId) {
        Map<String, Object> document = documentPourCycle(id);
        verifierPersonnel(acteurId);
        if (!"ACCEPTE".equals(document.get("statut"))) {
            throw new IllegalArgumentException("Seule une demande acceptée peut être appliquée.");
        }
        LocalDate dateEffet = date(document.get("date_effet"));
        if (dateEffet != null && dateEffet.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException(
                    "Cette demande sera applicable à partir du " + dateEffet.format(JOUR) + ".");
        }
        LocalDate effet = dateEffet == null ? LocalDate.now() : dateEffet;
        verifierLaDemandePrecedente(document);
        empechement(document, effet).ifPresent(raison -> {
            throw new IllegalArgumentException(raison + " Annulez cette demande : elle ne pourra pas être appliquée.");
        });
        changerStatut(document, "APPLIQUE", List.of("ACCEPTE"), "Seule une demande acceptée peut être appliquée.");
        produireEffet(document, acteurId, effet);
        notificationRepository.notifierDocumentApplique(id, acteurId);
        journaliser(document, acteurId, "APPLICATION_DOCUMENT", "Application de la demande ");
    }

    /**
     * Juste après un accord : la date d'effet atteinte, la demande s'applique aussitôt
     * (dans sa propre transaction) ; plus tard, elle s'appliquera seule ce jour-là.
     * Rend { id, message, date_effet, applique, raison? } : un échec garde l'accord, et
     * l'application automatique réessaiera (un échange de postes, par exemple, attend
     * l'accord de l'autre demande).
     */
    public Map<String, Object> appliquerSiEcheance(Long id, Integer acteurId) {
        Map<String, Object> document = documentPourCycle(id);
        LocalDate effet = date(document.get("date_effet"));
        Map<String, Object> resultat = new java.util.LinkedHashMap<>();
        resultat.put("id", id);
        resultat.put("date_effet", effet == null ? null : effet.toString());
        if (effet != null && effet.isAfter(LocalDate.now())) {
            resultat.put("applique", false);
            resultat.put("message", "Demande acceptée : elle s'appliquera automatiquement le " + effet.format(JOUR) + ".");
            return resultat;
        }
        try {
            if (transactionManager == null) {
                appliquerDocument(id, acteurId);
            } else {
                new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                        .executeWithoutResult(statut -> appliquerDocument(id, acteurId));
            }
            resultat.put("applique", true);
            resultat.put("message", "Demande acceptée et appliquée : son effet est produit.");
        } catch (RuntimeException refus) {
            // La raison seule : l'accord est gardé, SYGPERS réessaiera (pas de conseil d'annuler ici).
            String raison = String.valueOf(refus.getMessage())
                    .replace(" Annulez cette demande : elle ne pourra pas être appliquée.", "");
            boolean echange = !partenairesDEchange(document).isEmpty();
            resultat.put("applique", false);
            resultat.put("raison", raison);
            resultat.put("echange", echange);
            resultat.put("message", echange
                    ? "Demande acceptée : elle fait partie d'un échange de postes et s'appliquera avec"
                            + " l'autre demande, automatiquement, dès que celle-ci sera acceptée."
                    : "Demande acceptée, mais pas encore appliquée : " + raison
                            + " SYGPERS réessaiera automatiquement chaque heure.");
        }
        return resultat;
    }

    /**
     * L'auteur (ou un chef) renonce à une demande créée ou acceptée : elle ne
     * prendra jamais effet. Annuler une demande acceptée exige un motif (l'accord
     * signé existe), gardé dans ses données et dans le journal.
     */
    @Transactional
    public void annulerDocument(Long id, Integer acteurId, String motif) {
        Map<String, Object> document = documentPourCycle(id);
        verifierAuteur(document, acteurId);
        String raison = texte(motif, 2000);
        String statut = String.valueOf(document.get("statut"));
        if (!"CREE".equals(statut) && !"ACCEPTE".equals(statut)) {
            throw new IllegalArgumentException("Seule une demande créée ou acceptée peut être annulée.");
        }
        if ("ACCEPTE".equals(statut) && raison == null) {
            throw new IllegalArgumentException(
                    "Indiquez pourquoi vous annulez cette demande : elle a déjà été acceptée.");
        }
        // Une retraite ou une mutation acceptée libère une place : un autre agent peut y compter.
        String nature = String.valueOf(document.get("type_code"));
        if ("ACCEPTE".equals(statut) && ("RETRAITE".equals(nature) || "MUTATION".equals(nature))) {
            Integer posteVise = "MUTATION".equals(nature)
                    ? entier(carte(carte(document.get("donnees")).get("situationDemandee")).get("posteId"))
                    : null;
            affectationService.empechementAnnulationDepart(((Number) document.get("employe_id")).intValue(), posteVise)
                    .ifPresent(raisonRefus -> {
                        throw new IllegalArgumentException(raisonRefus);
                    });
        }
        if (!documentRhRepository.annuler(((Number) document.get("id")).longValue(), raison, acteurId,
                List.of("CREE", "ACCEPTE"))) {
            throw new IllegalArgumentException("Seule une demande créée ou acceptée peut être annulée.");
        }
        journaliser(document, acteurId, "ANNULATION_DOCUMENT", "Annulation de la demande ",
                raison == null ? "" : " : " + raison);
    }

    /** Les partenaires d'échange d'une demande de mutation ; vide pour toute autre demande. */
    private java.util.Set<Integer> partenairesDEchange(Map<String, Object> document) {
        if (!"MUTATION".equals(document.get("type_code"))) {
            return java.util.Set.of();
        }
        java.util.Set<Integer> partenaires = documentRhRepository.partenairesDEchange(
                ((Number) document.get("id")).longValue());
        return partenaires == null ? java.util.Set.of() : partenaires;
    }

    /**
     * Une demande à la suite d'une autre ne s'applique qu'une fois celle-ci appliquée :
     * elle part de la situation que l'autre donne. Encore en cours, l'autre passe d'abord
     * (l'application automatique réessaiera) ; refusée ou annulée, l'empêchement le dit.
     */
    private void verifierLaDemandePrecedente(Map<String, Object> document) {
        Long suiteDe = DemandeApplicabiliteService.suiteDe(carte(document.get("donnees")));
        if (suiteDe == null) {
            return;
        }
        documentRhRepository.trouverPourCycle(suiteDe)
                .filter(base -> "CREE".equals(base.get("statut")) || "ACCEPTE".equals(base.get("statut")))
                .ifPresent(base -> {
                    LocalDate effet = date(base.get("date_effet"));
                    throw new IllegalArgumentException("Cette demande est la suite de la demande "
                            + base.get("reference_document")
                            + (effet == null ? "" : ", qui prend effet le " + effet.format(JOUR))
                            + " : appliquez d'abord celle-ci.");
                });
    }

    /** Ce qui empêche définitivement cette demande de produire son effet à cette date. */
    private Optional<String> empechement(Map<String, Object> document, LocalDate effet) {
        Map<String, Object> aVerifier = new java.util.HashMap<>(document);
        aVerifier.put("date_effet", effet);
        return applicabilite.empechement(aVerifier);
    }

    /**
     * Une demande appliquée, refusée ou annulée se range aux archives. Son statut
     * ne change pas : il garde l'issue de la demande, et elle peut en ressortir.
     */
    @Transactional
    public void archiverDocument(Long id, Integer acteurId) {
        Map<String, Object> document = documentPourCycle(id);
        if (document.get("archive_le") != null) {
            throw new IllegalArgumentException("Ce document est déjà aux archives.");
        }
        if (!documentRhRepository.archiver(id, acteurId)) {
            throw new IllegalArgumentException("Seule une demande appliquée, refusée ou annulée peut être archivée.");
        }
        journaliser(document, acteurId, "ARCHIVAGE_DOCUMENT", "Archivage du document ");
    }

    /** Un document archivé ressort des archives, avec le statut qu'il avait. */
    @Transactional
    public void desarchiverDocument(Long id, Integer acteurId) {
        Map<String, Object> document = documentPourCycle(id);
        if (!documentRhRepository.desarchiver(id)) {
            throw new IllegalArgumentException("Ce document n'est pas aux archives.");
        }
        journaliser(document, acteurId, "DESARCHIVAGE_DOCUMENT", "Sortie des archives du document ");
    }

    private void produireEffet(Map<String, Object> document, Integer acteurId, LocalDate effet) {
        Integer employeId = entier(document.get("employe_id"));
        Object signataire = document.get("decision_signataire");
        String reference = (signataire == null ? "" : "Décision signée par " + signataire + " — ")
                + "demande " + document.get("reference_document");
        Map<String, Object> donnees = carte(document.get("donnees"));
        switch (String.valueOf(document.get("type_code"))) {
            case "AVANCEMENT" -> avancementService.confirmer(employeId, acteurId, effet, reference);
            case "TITULARISATION" -> titularisationService.titulariser(employeId, acteurId, effet, reference);
            case "RECLASSEMENT" -> {
                if (reclassementService == null) {
                    throw new IllegalStateException("Le reclassement n'est pas disponible.");
                }
                reclassementService.confirmer(employeId, acteurId, effet, reference);
            }
            case "MUTATION" -> {
                DemandeApplicabiliteService.CibleMutation cible = applicabilite.cibleMutation(employeId, donnees);
                affectationService.modifierAffectation(employeId, acteurId, cible.posteId(), cible.serviceId(),
                        effet, reference, reference);
            }
            case "RETRAITE" -> retraiteService.prendreRetraite(employeId, acteurId, effet, reference);
            case "CONGE" -> {
                LocalDate debut = date(donnees.get("dateDebut"));
                LocalDate fin = date(donnees.get("dateFin"));
                if (debut == null || fin == null) {
                    throw new IllegalArgumentException("Cette demande de congé ne précise pas ses dates.");
                }
                congeService.prendreConge(employeId, acteurId, debut, fin,
                        ((Number) document.get("id")).longValue(), reference);
            }
            default -> {
                // Les autres types n'ont pas d'effet automatique : ils sont seulement marqués appliqués.
            }
        }
    }

    private Map<String, Object> documentPourCycle(Long id) {
        if (id == null || id <= 0) {
            throw new IllegalArgumentException("L'identifiant du document est invalide.");
        }
        return documentRhRepository.trouverPourCycle(id)
                .orElseThrow(() -> new IllegalArgumentException("Le document demandé n'existe pas."));
    }

    /** L'auteur renonce à sa demande ; un chef peut aussi annuler celle d'un autre. */
    private void verifierAuteur(Map<String, Object> document, Integer acteurId) {
        if (acteurId == null || acteurId <= 0) {
            throw new IllegalArgumentException("L'utilisateur connecté est inconnu.");
        }
        Object auteur = document.get("auteur_id");
        boolean estAuteur = auteur instanceof Number number && number.intValue() == acteurId;
        if (!estAuteur && !utilisateurRepository.estChefActif(acteurId)) {
            throw new AccesRefuseException("Seul l'auteur de la demande ou un chef peut l'annuler.");
        }
    }

    /** Saisir une réponse ou appliquer une demande acceptée : tout agent actif du Service du Personnel. */
    private void verifierPersonnel(Integer acteurId) {
        if (acteurId == null || acteurId <= 0 || !utilisateurRepository.estAgentSpersActif(acteurId)) {
            throw new AccesRefuseException("Seul un agent actif du Service du Personnel peut le faire.");
        }
    }

    private static String texte(String valeur, int longueurMax) {
        if (valeur == null || valeur.isBlank()) {
            return null;
        }
        String propre = valeur.trim();
        if (propre.length() > longueurMax) {
            throw new IllegalArgumentException("Un texte dépasse " + longueurMax + " caractères.");
        }
        return propre;
    }

    private void changerStatut(Map<String, Object> document, String vers, List<String> depuis, String refus) {
        Long id = ((Number) document.get("id")).longValue();
        if (!documentRhRepository.changerStatut(id, vers, depuis)) {
            throw new IllegalArgumentException(refus);
        }
    }

    private void journaliser(Map<String, Object> document, Integer acteurId, String type, String libelle) {
        journaliser(document, acteurId, type, libelle, "");
    }

    private void journaliser(Map<String, Object> document, Integer acteurId, String type, String libelle,
                             String suite) {
        Object reference = document.get("reference_document");
        activiteService.enregistrer(
                acteurId,
                entier(document.get("employe_id")),
                type,
                libelle + (reference == null ? document.get("id") : reference) + suite
        );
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
        return valeur == null ? null : LocalDate.parse(valeur.toString());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> carte(Object valeur) {
        return valeur instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }
}
