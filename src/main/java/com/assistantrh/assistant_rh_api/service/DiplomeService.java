package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.exception.AccesRefuseException;
import com.assistantrh.assistant_rh_api.exception.DiplomeDejaEnregistreException;
import com.assistantrh.assistant_rh_api.repository.DiplomeRepository;
import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Service
public class DiplomeService {

    private final DiplomeRepository diplomeRepository;
    private final EmployeRepository employeRepository;
    private final UtilisateurRepository utilisateurRepository;
    private final ActiviteService activiteService;

    public DiplomeService(
            DiplomeRepository diplomeRepository,
            EmployeRepository employeRepository,
            UtilisateurRepository utilisateurRepository,
            ActiviteService activiteService
    ) {
        this.diplomeRepository = diplomeRepository;
        this.employeRepository = employeRepository;
        this.utilisateurRepository = utilisateurRepository;
        this.activiteService = activiteService;
    }

    public Map<String, Object> obtenirOptionsFormulaire(
            Integer acteurId,
            Integer niveauId,
            Integer domaineId
    ) {
        verifierActeur(acteurId);
        if (niveauId != null && (niveauId <= 0
                || !diplomeRepository.niveauExiste(niveauId))) {
            throw new IllegalArgumentException("Le niveau de diplôme est invalide.");
        }
        if (domaineId != null && (niveauId == null || domaineId <= 0
                || !diplomeRepository.domaineDisponible(niveauId, domaineId))) {
            throw new IllegalArgumentException(
                    "Le domaine n'est pas proposé pour le niveau sélectionné."
            );
        }

        return Map.of(
                "niveaux", diplomeRepository.findNiveauxFormulaire(),
                "domaines", diplomeRepository.findDomainesFormulaire(niveauId),
                "etablissements", niveauId == null || domaineId == null
                        ? List.of()
                        : diplomeRepository.findEtablissementsFormulaire(
                                niveauId, domaineId
                        ),
                "mentions", diplomeRepository.findMentionsFormulaire()
        );
    }

    public List<Map<String, Object>> obtenirDiplomes(
            Integer employeId,
            Integer acteurId
    ) {
        verifierAgent(employeId);
        verifierActeur(acteurId);
        return diplomeRepository.findByEmployeId(employeId);
    }

    @Transactional
    /** Ajoute le diplôme et renvoie son identifiant (pour y attacher la pièce scannée). */
    public Integer ajouterDiplome(
            Integer employeId,
            Integer acteurId,
            Integer niveauId,
            Integer domaineId,
            Integer etablissementId,
            LocalDate dateObtention,
            Integer mentionId,
            String observation
    ) {
        verifierAgent(employeId);
        verifierActeur(acteurId);
        if (!diplomeRepository.verrouillerEmploye(employeId)) {
            throw new IllegalArgumentException("L'agent demandé n'existe pas.");
        }
        if (niveauId == null || niveauId <= 0) {
            throw new IllegalArgumentException("Le niveau de diplôme est obligatoire.");
        }
        if (domaineId == null || domaineId <= 0) {
            throw new IllegalArgumentException("Le domaine d'études est obligatoire.");
        }
        if (etablissementId == null || etablissementId <= 0) {
            throw new IllegalArgumentException("L'établissement est obligatoire.");
        }
        if (dateObtention == null || dateObtention.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException(
                    "La date d'obtention est obligatoire et ne peut pas être future."
            );
        }
        String observationNormalisee = validerTexte(
                observation, "L'observation", 2000, false
        );
        Map<String, Object> offre = diplomeRepository.findOffreFormulaire(
                        niveauId, domaineId, etablissementId
                )
                .orElseThrow(() -> new IllegalArgumentException(
                        "L'établissement ne propose pas ce niveau dans le domaine sélectionné."
                ));
        if (mentionId != null
                && diplomeRepository.findMentionFormulaire(mentionId).isEmpty()) {
            throw new IllegalArgumentException(
                    "La mention sélectionnée n'existe pas ou n'est plus active."
            );
        }
        Map<String, Object> agent = employeRepository.findById(employeId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "L'agent demandé n'existe pas."
                ));
        // Un diplôme ne s'obtient pas avant la naissance (protège aussi d'une année mal saisie, « 0024 »).
        LocalDate naissance = jour(agent.get("date_naissance"));
        if (naissance != null && dateObtention.isBefore(naissance)) {
            throw new IllegalArgumentException(
                    "La date d'obtention ne peut pas précéder la date de naissance de l'agent ("
                            + naissance.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + ")."
            );
        }

        Integer diplomeId;
        try {
            diplomeId = diplomeRepository.ajouter(
                    employeId,
                    niveauId,
                    domaineId,
                    etablissementId,
                    java.sql.Date.valueOf(dateObtention),
                    mentionId,
                    observationNormalisee
            );
            if (diplomeId == null) {
                throw new IllegalStateException(
                        "Le diplôme n'a pas pu être enregistré."
                );
            }
        } catch (DuplicateKeyException exception) {
            throw new DiplomeDejaEnregistreException();
        }

        activiteService.enregistrer(
                acteurId,
                employeId,
                "CREATION",
                "Ajout du diplôme "
                        + offre.get("niveau")
                        + " en "
                        + offre.get("domaine")
                        + " à "
                        + offre.get("etablissement")
                        + " pour l'agent "
                        + agent.get("matricule")
        );
        return diplomeId;
    }

    @Transactional
    public void demanderAjoutEtablissement(
            Integer acteurId,
            String nom,
            String ville
    ) {
        verifierActeur(acteurId);
        String nomNormalise = validerTexte(nom, "Le nom de l'établissement", 255, true);
        String villeNormalisee = validerTexte(ville, "La ville", 255, false);
        if (diplomeRepository.ajouterDemandeEtablissement(
                nomNormalise, villeNormalisee
        ) != 1) {
            throw new IllegalStateException(
                    "Un établissement portant ce nom existe déjà ou est déjà en attente de validation."
            );
        }
    }

    /** Les propositions à valider, avec les niveaux et domaines où les rattacher. */
    public Map<String, Object> etablissementsAValider(Integer acteurId) {
        verifierActeur(acteurId);
        return Map.of(
                "etablissements", diplomeRepository.findEtablissementsAValider(),
                "niveaux", diplomeRepository.findNiveauxFormulaire(),
                "domaines", diplomeRepository.findDomainesActifs()
        );
    }

    /**
     * Valide une proposition : nom et ville éventuellement corrigés, et le niveau et le
     * domaine du diplôme, sans quoi l'établissement n'apparaîtrait dans aucun formulaire.
     */
    @Transactional
    public void validerEtablissement(Integer acteurId, Integer id, String nom, String ville,
                                     Integer niveauId, Integer domaineId) {
        verifierChef(acteurId);
        String nomNormalise = validerTexte(nom, "Le nom de l'établissement", 250, true);
        String villeNormalisee = validerTexte(ville, "La ville", 150, false);
        if (niveauId == null || !diplomeRepository.niveauExiste(niveauId)) {
            throw new IllegalArgumentException("Choisissez le niveau du diplôme.");
        }
        if (domaineId == null || !diplomeRepository.domaineActif(domaineId)) {
            throw new IllegalArgumentException("Choisissez le domaine du diplôme.");
        }
        int valides;
        try {
            valides = diplomeRepository.validerEtablissement(id, nomNormalise, villeNormalisee);
        } catch (DuplicateKeyException doublon) {
            throw new IllegalArgumentException("Un autre établissement porte déjà ce nom.");
        }
        if (valides != 1) {
            throw new IllegalArgumentException("Cet établissement n'attend plus de validation.");
        }
        diplomeRepository.ajouterOffreFormation(niveauId, domaineId, id);
        activiteService.enregistrer(acteurId, null, "VALIDATION",
                "Validation de l'établissement proposé « " + nomNormalise + " »");
    }

    /** Refuse une proposition : elle est supprimée. */
    @Transactional
    public void refuserEtablissement(Integer acteurId, Integer id) {
        verifierChef(acteurId);
        List<Map<String, Object>> propositions = diplomeRepository.findEtablissementsAValider();
        String nom = propositions.stream().filter(ligne -> String.valueOf(id).equals(String.valueOf(ligne.get("id"))))
                .map(ligne -> String.valueOf(ligne.get("nom"))).findFirst().orElse(null);
        if (nom == null || diplomeRepository.supprimerEtablissementAValider(id) != 1) {
            throw new IllegalArgumentException("Cet établissement n'attend plus de validation.");
        }
        activiteService.enregistrer(acteurId, null, "MODIFICATION",
                "Refus de l'établissement proposé « " + nom + " »");
    }

    private void verifierChef(Integer acteurId) {
        if (acteurId == null || acteurId <= 0 || !utilisateurRepository.estChefActif(acteurId)) {
            throw new AccesRefuseException("Seul le chef du Service du Personnel valide les établissements proposés.");
        }
    }

    private void verifierActeur(Integer acteurId) {
        if (acteurId == null || acteurId <= 0
                || !utilisateurRepository.estAgentSpersActif(acteurId)) {
            throw new AccesRefuseException(
                    "L'acteur n'est pas un utilisateur actif autorisé du Service du Personnel."
            );
        }
    }

    private void verifierAgent(Integer employeId) {
        if (employeId == null || employeId <= 0) {
            throw new IllegalArgumentException("L'identifiant de l'agent est invalide.");
        }
        if (employeRepository.findById(employeId).isEmpty()) {
            throw new IllegalArgumentException("L'agent demandé n'existe pas.");
        }
    }

    private String validerTexte(
            String value,
            String label,
            int maximum,
            boolean required
    ) {
        String normalized = value == null || value.isBlank()
                ? null
                : value.trim();
        if (required && normalized == null) {
            throw new IllegalArgumentException(label + " est obligatoire.");
        }
        if (normalized != null && normalized.length() > maximum) {
            throw new IllegalArgumentException(
                    label + " ne peut pas dépasser " + maximum + " caractères."
            );
        }
        return normalized;
    }

    private static LocalDate jour(Object valeur) {
        if (valeur instanceof LocalDate date) {
            return date;
        }
        if (valeur instanceof java.sql.Date date) {
            return date.toLocalDate();
        }
        return valeur == null ? null : LocalDate.parse(valeur.toString().substring(0, 10));
    }
}
