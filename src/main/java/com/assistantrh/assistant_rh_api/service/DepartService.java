package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.exception.AccesRefuseException;
import com.assistantrh.assistant_rh_api.repository.DepartRepository;
import com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Le départ d'un agent pour un autre motif que la retraite (démission, fin de
 * contrat, détachement, disponibilité, décès, licenciement). Il enregistre une
 * décision déjà signée ; la retraite garde son propre parcours.
 */
@Service
public class DepartService {

    static final Set<String> MOTIFS = Set.of("DEMISSION", "FIN_CONTRAT", "DETACHEMENT", "DISPONIBILITE",
            "DECES", "LICENCIEMENT");

    /** Le motif d'un départ en clair (RETRAITE : la retraite s'inscrit aussi parmi les départs). */
    public static final Map<String, String> LIBELLES_MOTIFS = Map.of(
            "DEMISSION", "démission", "FIN_CONTRAT", "fin de contrat", "DETACHEMENT", "détachement",
            "DISPONIBILITE", "mise en disponibilité", "LICENCIEMENT", "licenciement", "DECES", "décès",
            "RETRAITE", "retraite");
    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final DepartRepository repository;
    private final SituationCarriereRepository situationRepository;
    private final UtilisateurRepository utilisateurRepository;
    private final ActiviteService activiteService;

    public DepartService(DepartRepository repository, SituationCarriereRepository situationRepository,
                         UtilisateurRepository utilisateurRepository, ActiviteService activiteService) {
        this.repository = repository;
        this.situationRepository = situationRepository;
        this.utilisateurRepository = utilisateurRepository;
        this.activiteService = activiteService;
    }

    @Transactional
    public Map<String, Object> enregistrer(Integer employeId, Integer acteurId, LocalDate dateDepart, String motif,
                                           String signataire, String observation) {
        if (acteurId == null || !utilisateurRepository.estAgentSpersActif(acteurId)) {
            throw new AccesRefuseException(
                    "L'acteur n'est pas un utilisateur actif autorisé du Service du Personnel.");
        }
        String code = motif == null ? "" : motif.trim().toUpperCase(Locale.ROOT);
        if ("RETRAITE".equals(code)) {
            throw new IllegalArgumentException(
                    "Un départ à la retraite s'enregistre par le bouton Retraite de la carrière, ou par une demande de retraite.");
        }
        if (!MOTIFS.contains(code)) {
            throw new IllegalArgumentException("Choisissez le motif du départ.");
        }
        return enregistrerDecision(employeId, acteurId, dateDepart, code, DecisionSignee.texte(signataire), observation);
    }

    /** Le départ, avec la référence de la décision déjà formée (décision directe ou programmée). */
    @Transactional
    public Map<String, Object> enregistrerDecision(Integer employeId, Integer acteurId, LocalDate dateDepart,
                                                   String motif, String reference, String observation) {
        if (acteurId == null || !utilisateurRepository.estAgentSpersActif(acteurId)) {
            throw new AccesRefuseException(
                    "L'acteur n'est pas un utilisateur actif autorisé du Service du Personnel.");
        }
        String code = motif == null ? "" : motif.trim().toUpperCase(Locale.ROOT);
        if (!MOTIFS.contains(code)) {
            throw new IllegalArgumentException("Choisissez le motif du départ.");
        }
        if (employeId == null || !situationRepository.verrouillerEmploye(employeId)) {
            throw new IllegalArgumentException("L'agent demandé n'existe pas.");
        }
        if (repository.departDe(employeId).isPresent()) {
            throw new IllegalArgumentException("Le départ de cet agent est déjà enregistré.");
        }
        if (dateDepart == null || dateDepart.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("La date de départ est obligatoire et ne peut pas être future.");
        }
        LocalDate embauche = repository.dateEmbauche(employeId).orElse(null);
        if (embauche != null && dateDepart.isBefore(embauche)) {
            throw new IllegalArgumentException("L'agent a été embauché le " + embauche.format(JOUR)
                    + " : il ne peut pas partir avant.");
        }
        String note = observation == null || observation.isBlank() ? null : observation.trim();
        if (note != null && note.length() > 1000) {
            throw new IllegalArgumentException("L'observation ne doit pas dépasser 1000 caractères.");
        }
        repository.enregistrer(employeId, dateDepart, code, reference, note, acteurId);
        activiteService.enregistrer(acteurId, employeId, "DEPART",
                "Départ de l'agent (" + code.toLowerCase(Locale.ROOT).replace('_', ' ') + ") le "
                        + dateDepart.format(JOUR) + " — " + reference);
        utilisateurRepository.fermerCompteDe(employeId).ifPresent(email ->
                activiteService.enregistrer(acteurId, employeId, "MODIFICATION",
                        "Fermeture du compte SYGPERS " + email + " : l'agent a quitté l'administration."));
        return Map.of("employeId", employeId, "message", "Départ enregistré.");
    }
}
