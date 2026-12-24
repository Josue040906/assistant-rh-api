package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import com.assistantrh.assistant_rh_api.repository.NotificationRepository;
import com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * La rétrogradation : l'agent descend à un échelon plus bas de son parcours, dans sa
 * catégorie, jusqu'au plus bas. Son indice est celui de la grille pour ce nouvel
 * échelon, et son ancienneté dans l'échelon repart de la date d'effet. Elle est
 * permise mais toujours signalée au chef du Service du Personnel.
 */
@Service
public class RetrogradationService {

    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final SituationCarriereRepository situations;
    private final EmployeRepository employes;
    private final NotificationRepository notifications;
    private final ActiviteService activites;

    public RetrogradationService(SituationCarriereRepository situations, EmployeRepository employes,
                                 NotificationRepository notifications, ActiviteService activites) {
        this.situations = situations;
        this.employes = employes;
        this.notifications = notifications;
        this.activites = activites;
    }

    /** La situation actuelle et les échelons plus bas possibles (du plus proche au plus bas). */
    public Map<String, Object> possibilites(Integer employeId) {
        Map<String, Object> actuelle = situationActuelle(employeId);
        Map<String, Object> resultat = new LinkedHashMap<>();
        resultat.put("actuel", Map.of("echelonId", actuelle.get("echelon_id"), "code", actuelle.get("grade_code"),
                "indice", actuelle.get("indice") == null ? "" : actuelle.get("indice")));
        List<Map<String, Object>> echelons = inferieurs(actuelle).stream().map(echelon -> {
            Map<String, Object> ligne = new LinkedHashMap<>(echelon);
            ligne.put("avertissement", avertissement(employeId, entier(echelon.get("echelon_id"))).orElse(null));
            return ligne;
        }).toList();
        resultat.put("echelons", echelons);
        return resultat;
    }

    /** Ce qui empêche cette rétrogradation à cette date ; vide si elle est possible. */
    public Optional<String> empechement(Integer employeId, Integer echelonId, LocalDate effet) {
        if (echelonId == null) {
            return Optional.of("Choisissez l'échelon où l'agent descend.");
        }
        if (!situations.enActivite(employeId)) {
            return Optional.of("L'agent n'est plus en activité.");
        }
        Optional<Map<String, Object>> situation = situations.findSituationActuelle(employeId);
        if (situation.isEmpty()) {
            return Optional.of("L'agent n'a pas de situation de carrière en cours.");
        }
        Map<String, Object> actuelle = situation.get();
        List<Map<String, Object>> possibles = inferieurs(actuelle);
        if (possibles.isEmpty()) {
            return Optional.of("L'agent est déjà au plus bas échelon de son parcours (" + actuelle.get("grade_code") + ").");
        }
        if (possibles.stream().noneMatch(echelon -> echelonId.equals(entier(echelon.get("echelon_id"))))) {
            return Optional.of("L'échelon choisi n'est pas plus bas que " + actuelle.get("grade_code")
                    + " dans le parcours de l'agent.");
        }
        LocalDate debut = date(actuelle.get("date_debut"));
        if (effet != null && debut != null && !effet.isAfter(debut)) {
            return Optional.of("La date d'effet doit être postérieure au début de l'échelon actuel (le "
                    + debut.format(JOUR) + ").");
        }
        return Optional.empty();
    }

    /** « Faly RAZAFY descendrait de 3C3E (indice 610) à 3C1E (indice 550) : 2 échelons plus bas. » */
    public Optional<String> avertissement(Integer employeId, Integer echelonId) {
        return phrase(employeId, echelonId, "descendrait", "");
    }

    /** La même descente, décidée : « Faly RAZAFY descend de 3C3E (…) à 3C1E (…) à compter du 24/12/2026 : … ». */
    public Optional<String> annonce(Integer employeId, Integer echelonId, LocalDate effet) {
        return phrase(employeId, echelonId, "descend", effet == null ? "" : " à compter du " + effet.format(JOUR));
    }

    private Optional<String> phrase(Integer employeId, Integer echelonId, String verbe, String quand) {
        Optional<Map<String, Object>> situation = situations.findSituationActuelle(employeId);
        if (situation.isEmpty() || echelonId == null) {
            return Optional.empty();
        }
        Map<String, Object> actuelle = situation.get();
        List<Map<String, Object>> possibles = inferieurs(actuelle);
        for (int rang = 0; rang < possibles.size(); rang++) {
            Map<String, Object> echelon = possibles.get(rang);
            if (echelonId.equals(entier(echelon.get("echelon_id")))) {
                String nom = employes.findById(employeId)
                        .map(agent -> (agent.get("prenom") + " " + agent.get("nom")).trim()).orElse("L'agent");
                int marches = rang + 1;
                return Optional.of(nom + " " + verbe + " de " + actuelle.get("grade_code") + " (indice "
                        + actuelle.get("indice") + ") à " + echelon.get("code") + " (indice " + echelon.get("indice")
                        + ")" + quand + " : " + marches + " échelon" + (marches > 1 ? "s" : "") + " plus bas.");
            }
        }
        return Optional.empty();
    }

    /** Prévient le chef du Service du Personnel d'une rétrogradation décidée. */
    public void notifier(Integer employeId, Integer acteurId, String avertissement, String motif) {
        notifications.notifierAvertissement(employeId, acteurId, "Rétrogradation",
                avertissement + (motif == null ? "" : " Motif : " + motif),
                "retrogradation:" + employeId + ":" + LocalDate.now() + ":" + avertissement.hashCode());
    }

    /** Applique la rétrogradation : la période en cours se ferme la veille, la nouvelle s'ouvre ce jour-là. */
    @Transactional
    public Map<String, Object> appliquer(Integer employeId, Integer acteurId, Integer echelonId, LocalDate effet,
                                         String reference, String motif) {
        if (effet == null || effet.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("La date d'effet est obligatoire et ne peut pas être future.");
        }
        if (!situations.verrouillerEmploye(employeId)) {
            throw new IllegalArgumentException("L'agent demandé n'existe pas.");
        }
        empechement(employeId, echelonId, effet).ifPresent(raison -> {
            throw new IllegalArgumentException(raison);
        });
        Map<String, Object> actuelle = situationActuelle(employeId);
        Integer avant = entier(actuelle.get("historique_id"));
        Integer categorie = entier(actuelle.get("categorie_id"));
        if (situations.fermerSituation(avant, Date.valueOf(effet.minusDays(1))) != 1) {
            throw new IllegalStateException("La période de carrière actuelle n'a pas pu être clôturée.");
        }
        if (situations.creerSituation(employeId, categorie, echelonId, Date.valueOf(effet)) != 1) {
            throw new IllegalStateException("La nouvelle période d'échelon n'a pas pu être créée.");
        }
        Map<String, Object> nouvelle = situationActuelle(employeId);
        situations.creerRetrogradation(employeId, avant, entier(nouvelle.get("historique_id")),
                Date.valueOf(effet), reference, motif);
        activites.enregistrer(acteurId, employeId, "MODIFICATION", "Rétrogradation de l'agent de "
                + actuelle.get("grade_code") + " à " + nouvelle.get("grade_code") + " à compter du "
                + effet.format(JOUR) + (motif == null ? "" : " (" + motif + ")"));
        return Map.of("employeId", employeId, "message", "Rétrogradation enregistrée : l'agent est maintenant "
                + nouvelle.get("grade_code") + ", indice " + nouvelle.get("indice") + ".");
    }

    private Map<String, Object> situationActuelle(Integer employeId) {
        return situations.findSituationActuelle(employeId)
                .orElseThrow(() -> new IllegalArgumentException("L'agent n'a pas de situation de carrière en cours."));
    }

    private List<Map<String, Object>> inferieurs(Map<String, Object> actuelle) {
        return situations.findEchelonsInferieurs(entier(actuelle.get("echelon_id")), entier(actuelle.get("categorie_id")));
    }

    private static Integer entier(Object valeur) {
        if (valeur instanceof Number nombre) {
            return nombre.intValue();
        }
        return valeur == null || valeur.toString().isBlank() ? null : Integer.valueOf(valeur.toString());
    }

    private static LocalDate date(Object valeur) {
        if (valeur instanceof Date sql) {
            return sql.toLocalDate();
        }
        if (valeur instanceof LocalDate jour) {
            return jour;
        }
        return valeur == null ? null : LocalDate.parse(valeur.toString());
    }
}
