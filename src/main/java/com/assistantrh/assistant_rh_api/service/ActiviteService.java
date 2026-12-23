package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.model.Activite;
import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.repository.ActiviteRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class ActiviteService {

    private static final Map<String, String> TYPES_ACTION = Map.ofEntries(
            Map.entry("CREATION_AGENT", "CREATION"),
            Map.entry("CREATION_COMPTE", "CREATION"),
            Map.entry("NOUVEAU_DOCUMENT", "CREATION"),
            Map.entry("MODIFICATION_AGENT", "MODIFICATION"),
            Map.entry("MODIFICATION_PROFIL", "MODIFICATION"),
            Map.entry("MODIFICATION_AFFECTATION", "MODIFICATION"),
            Map.entry("MODIFICATION_DOCUMENT", "MODIFICATION"),
            Map.entry("ARCHIVAGE_DOCUMENT", "MODIFICATION"),
            Map.entry("DESARCHIVAGE_DOCUMENT", "MODIFICATION"),
            Map.entry("ANNULATION_DOCUMENT", "MODIFICATION"),
            // Appliquer une demande produit son effet : c'est une validation.
            Map.entry("APPLICATION_DOCUMENT", "VALIDATION"),
            // La réponse reçue sur papier : acceptée (validation) ou refusée.
            Map.entry("ACCEPTATION_DOCUMENT", "VALIDATION"),
            Map.entry("REFUS_DOCUMENT", "REFUS"),
            Map.entry("CONGE", "MODIFICATION"),
            Map.entry("RETRAITE", "MODIFICATION"),
            Map.entry("DEPART", "MODIFICATION"),
            Map.entry("TITULARISATION", "MODIFICATION"),
            Map.entry("APPROBATION_COMPTE", "VALIDATION"),
            Map.entry("REFUS_COMPTE", "REFUS"),
            Map.entry("GENERATION_DOCUMENT", "GENERATION"),
            Map.entry("TELEVERSEMENT_PHOTO", "TELEVERSEMENT")
    );
    private static final Set<String> TYPES_ACTION_VALIDES = Set.of(
            "CREATION",
            "MODIFICATION",
            "SUPPRESSION",
            "VALIDATION",
            "REFUS",
            "GENERATION",
            "TELEVERSEMENT"
    );

    private final ActiviteRepository activiteRepository;

    public ActiviteService(ActiviteRepository activiteRepository) {
        this.activiteRepository = activiteRepository;
    }

    public Integer enregistrer(
            Integer acteurId,
            Integer employeId,
            String typeAction,
            String description
    ) {
        if (acteurId != null && acteurId <= 0) {
            throw new IllegalArgumentException(
                    "L'identifiant de l'acteur doit être positif."
            );
        }
        if (employeId != null && employeId <= 0) {
            throw new IllegalArgumentException(
                    "L'identifiant de l'agent concerné doit être positif."
            );
        }
        if (typeAction == null || typeAction.isBlank()) {
            throw new IllegalArgumentException(
                    "Le type de l'activité est obligatoire."
            );
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException(
                    "La description de l'activité est obligatoire."
            );
        }

        Integer acteurAuthentifie = lireActeurAuthentifie();
        Integer acteurEffectif = acteurAuthentifie == null
                ? acteurId
                : acteurAuthentifie;
        String typeNormalise = normaliserTypeAction(typeAction);

        return activiteRepository.enregistrerEtRetournerId(
                acteurEffectif, employeId, typeNormalise, description.trim()
        );
    }

    /** limit facultatif (1 à 100) ; sans limit, toutes les activités. */
    public List<Activite> listerMesActivites(Integer limit, Integer offset) {
        Integer acteurId = lireActeurAuthentifie();
        if (acteurId == null || acteurId <= 0) {
            throw new IllegalArgumentException(
                    "L'identifiant de l'utilisateur connecté est invalide."
            );
        }
        if (limit != null && (limit < 1 || limit > 100)) {
            throw new IllegalArgumentException("limit doit être compris entre 1 et 100.");
        }
        if (offset != null && offset < 0) {
            throw new IllegalArgumentException("offset doit être positif ou nul.");
        }
        return activiteRepository.findByActeurId(acteurId, limit, offset == null ? 0 : offset);
    }

    /** Les comptes et leur activité (vue du chef du Service du Personnel). */
    public List<Map<String, Object>> listerUtilisateurs() {
        // La dernière activité à l'heure de SYGPERS, comme dateHeure du journal :
        // un horodatage brut partirait en temps universel (22:46Z pour 01:46 le lendemain).
        return activiteRepository.utilisateursEtActivite().stream()
                .map(compte -> {
                    if (!(compte.get("derniere_activite") instanceof java.sql.Timestamp moment)) {
                        return compte;
                    }
                    Map<String, Object> local = new java.util.LinkedHashMap<>(compte);
                    local.put("derniere_activite", moment.toLocalDateTime());
                    return local;
                })
                .toList();
    }

    /**
     * Le compte et les activités d'un utilisateur, de la plus récente à la plus
     * ancienne. Le droit (chef actif) est vérifié par le contrôleur.
     */
    public Map<String, Object> activitesDe(int utilisateurId, Integer limit, Integer offset) {
        if (utilisateurId <= 0) {
            throw new IllegalArgumentException("L'identifiant de l'utilisateur doit être positif.");
        }
        if (limit != null && (limit < 1 || limit > 100)) {
            throw new IllegalArgumentException("limit doit être compris entre 1 et 100.");
        }
        if (offset != null && offset < 0) {
            throw new IllegalArgumentException("offset doit être positif ou nul.");
        }
        List<Map<String, Object>> compte = activiteRepository.utilisateur(utilisateurId);
        if (compte.isEmpty()) {
            throw new IllegalArgumentException("Cet utilisateur n'existe pas.");
        }
        Map<String, Object> resultat = new java.util.LinkedHashMap<>(compte.get(0));
        resultat.put("activites", activiteRepository.findByActeurId(
                utilisateurId, limit, offset == null ? 0 : offset));
        return resultat;
    }

    private Integer lireActeurAuthentifie() {
        if (!(RequestContextHolder.getRequestAttributes()
                instanceof ServletRequestAttributes attributes)) {
            return null;
        }

        HttpServletRequest request = attributes.getRequest();
        Object acteurId = request.getAttribute(
                ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE
        );
        return acteurId instanceof Integer id ? id : null;
    }

    private String normaliserTypeAction(String typeAction) {
        String normalise = typeAction.trim().toUpperCase(Locale.ROOT);
        String standardise = TYPES_ACTION.getOrDefault(normalise, normalise);
        if (!TYPES_ACTION_VALIDES.contains(standardise)) {
            throw new IllegalArgumentException(
                    "Le type d'activité n'est pas reconnu."
            );
        }
        return standardise;
    }
}