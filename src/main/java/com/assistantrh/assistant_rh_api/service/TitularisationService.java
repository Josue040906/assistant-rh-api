package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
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
 * Titularisation : un agent contractuel ou stagiaire devient fonctionnaire. Il
 * garde sa catégorie ; son grade de fonctionnaire est celui de même indice
 * s'il existe, sinon le premier d'indice supérieur (GradeParIndice). Un humain
 * confirme la titularisation ; le grade, lui, n'est pas au choix.
 */
@Service
public class TitularisationService {

    /** Les brouillons d'e-mail à l'agent (facultatif : absent dans les tests unitaires). */
    private MessageAgentService messages;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setMessages(MessageAgentService messages) {
        this.messages = messages;
    }
    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final SituationCarriereRepository situationRepository;
    private final EmployeRepository employeRepository;
    private final UtilisateurRepository utilisateurRepository;
    private final ActiviteService activiteService;

    public TitularisationService(
            SituationCarriereRepository situationRepository,
            EmployeRepository employeRepository,
            UtilisateurRepository utilisateurRepository,
            ActiviteService activiteService
    ) {
        this.situationRepository = situationRepository;
        this.employeRepository = employeRepository;
        this.utilisateurRepository = utilisateurRepository;
        this.activiteService = activiteService;
    }

    public Map<String, Object> analyser(Integer employeId) {
        Map<String, Object> analyse = analyser(employeId, LocalDate.now());
        // Pas encore possible faute de durée accomplie : programmable pour le jour où elle le sera.
        if (!Boolean.TRUE.equals(analyse.get("possible")) && analyse.get("possibleLe") instanceof LocalDate le
                && le.isAfter(LocalDate.now())) {
            Map<String, Object> plusTard = analyser(employeId, le);
            if (Boolean.TRUE.equals(plusTard.get("possible")) && plusTard.get("suggestion") != null) {
                Map<String, Object> resultat = new LinkedHashMap<>(analyse);
                resultat.put("programmable", Map.of("des", le, "suggestion", plusTard.get("suggestion")));
                return resultat;
            }
        }
        return analyse;
    }

    /** La titularisation au jour « au » : la durée minimale du grade actuel doit être accomplie ce jour-là. */
    public Map<String, Object> analyser(Integer employeId, LocalDate au) {
        return analyser(employeId, au, null);
    }

    /** depart : la situation d'où partir (demande à la suite d'une autre), ou null pour l'actuelle. */
    public Map<String, Object> analyser(Integer employeId, LocalDate au, PointDeDepart depart) {
        if (employeId == null || employeId <= 0) {
            throw new IllegalArgumentException("L'identifiant de l'agent est invalide.");
        }
        Map<String, Object> employe = depart != null ? depart.employe() : employeRepository.findById(employeId)
                .orElseThrow(() -> new IllegalArgumentException("L'agent demandé n'existe pas."));
        Optional<Map<String, Object>> situation = depart != null ? Optional.ofNullable(depart.situation())
                : situationRepository.findSituationActuelle(employeId);
        Integer categorieId = situation.map(s -> entier(s.get("categorie_id"))).orElse(null);
        List<Map<String, Object>> options = categorieId == null
                ? List.of() : situationRepository.findGradesDuParcours("FONCTIONNAIRE", categorieId);
        Integer indiceActuel = situation.map(s -> entier(s.get("indice"))).orElse(null);

        // La titularisation vient après la durée minimale du grade actuel (une donnée de la
        // grille, par exemple 1 an pour le stage) : jamais avant d'avoir accompli ce temps.
        LocalDate possibleLe = situation
                .filter(s -> s.get("date_debut") != null && s.get("duree_min") instanceof Number)
                .map(s -> date(s.get("date_debut")).plusYears(((Number) s.get("duree_min")).longValue()))
                .orElse(null);

        String raison = null;
        if ("Fonctionnaire".equals(employe.get("type_emploi"))) {
            raison = "L'agent est déjà fonctionnaire.";
        } else if (employe.get("date_depart") != null) {
            raison = "L'agent a quitté le service.";
        } else if (situation.isEmpty()) {
            raison = "L'agent n'a pas de situation de carrière en cours.";
        } else if (options.isEmpty()) {
            raison = "La catégorie de l'agent n'a pas de grade de fonctionnaire dans la grille indiciaire.";
        } else if (possibleLe != null && possibleLe.isAfter(au)) {
            raison = "La durée minimale du grade " + situation.get().get("grade_code") + " ("
                    + situation.get().get("duree_min") + " an" + (((Number) situation.get().get("duree_min")).intValue() > 1 ? "s" : "")
                    + ") n'est pas encore accomplie : titularisation possible à partir du " + possibleLe.format(JOUR) + ".";
        }

        Map<String, Object> actuelle = new LinkedHashMap<>();
        situation.ifPresent(s -> {
            actuelle.put("echelonId", s.get("echelon_id"));
            actuelle.put("gradeCode", s.get("grade_code"));
            actuelle.put("gradeLibelle", s.get("grade_libelle"));
            actuelle.put("indice", s.get("indice"));
            actuelle.put("categorie", s.get("categorie_code"));
            actuelle.put("dateDebut", s.get("date_debut"));
        });

        Map<String, Object> resultat = new LinkedHashMap<>();
        resultat.put("employeId", employeId);
        resultat.put("typeEmploi", employe.get("type_emploi"));
        resultat.put("possible", raison == null);
        resultat.put("possibleLe", possibleLe);
        resultat.put("raison", raison);
        resultat.put("situationActuelle", actuelle);
        resultat.put("options", options);
        resultat.put("suggestion", raison == null ? GradeParIndice.retenu(options, indiceActuel).orElse(null) : null);
        return resultat;
    }

    /** Le passage au statut de fonctionnaire, par le bouton direct ou par une demande appliquée. */
    @Transactional
    public Map<String, Object> titulariser(
            Integer employeId, Integer acteurId, LocalDate dateEffet, String referenceActe
    ) {
        if (acteurId == null || acteurId <= 0 || !utilisateurRepository.estAgentSpersActif(acteurId)) {
            throw new IllegalArgumentException(
                    "L'acteur n'est pas un utilisateur actif autorisé du Service du Personnel.");
        }
        if (dateEffet == null || dateEffet.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("La date d'effet est obligatoire et ne peut pas être future.");
        }
        if (employeId == null || !situationRepository.verrouillerEmploye(employeId)) {
            throw new IllegalArgumentException("L'agent demandé n'existe pas.");
        }
        Map<String, Object> analyse = analyser(employeId, dateEffet);
        if (!Boolean.TRUE.equals(analyse.get("possible"))) {
            throw new IllegalArgumentException(String.valueOf(analyse.get("raison")));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> grade = (Map<String, Object>) analyse.get("suggestion");
        Integer echelonId = entier(grade.get("echelon_id"));

        Map<String, Object> situation = situationRepository.findSituationActuelle(employeId).orElseThrow();
        LocalDate debutActuel = ((java.sql.Date) situation.get("date_debut")).toLocalDate();
        if (!dateEffet.isAfter(debutActuel)) {
            throw new IllegalArgumentException("La date d'effet doit suivre le début de la situation actuelle ("
                    + debutActuel.format(JOUR) + ").");
        }
        if (analyse.get("possibleLe") instanceof LocalDate possibleLe && dateEffet.isBefore(possibleLe)) {
            throw new IllegalArgumentException("La durée minimale du grade actuel n'est accomplie que le "
                    + possibleLe.format(JOUR) + " : la titularisation ne peut pas prendre effet avant.");
        }
        Integer historiqueAvant = entier(situation.get("historique_id"));
        Integer categorieId = entier(situation.get("categorie_id"));
        if (situationRepository.fermerSituation(historiqueAvant, Date.valueOf(dateEffet.minusDays(1))) != 1
                || situationRepository.passerAuTypeDuGrade(employeId, echelonId) != 1
                || situationRepository.creerSituation(employeId, categorieId, echelonId, Date.valueOf(dateEffet)) != 1) {
            throw new IllegalStateException("La titularisation n'a pas pu être enregistrée.");
        }
        Integer historiqueApres = situationRepository.findSituationActuelle(employeId)
                .map(s -> entier(s.get("historique_id"))).orElseThrow();
        situationRepository.creerAvancement(employeId, historiqueAvant, historiqueApres,
                Date.valueOf(dateEffet), referenceActe, "Titularisation");

        Object matricule = employeRepository.findById(employeId).map(e -> e.get("matricule")).orElse(employeId);
        activiteService.enregistrer(acteurId, employeId, "TITULARISATION",
                "Titularisation de l'agent " + matricule + " : " + situation.get("grade_code")
                        + " (indice " + situation.get("indice") + ") vers " + grade.get("code")
                        + " (indice " + grade.get("indice") + ") à compter du " + dateEffet.format(JOUR)
                        + (referenceActe == null ? "" : " — " + referenceActe));
        if (messages != null) {
            messages.titularisationEnregistree(employeId, dateEffet);
        }
        return Map.of("employeId", employeId, "message", "Titularisation enregistrée.");
    }

    private static Integer entier(Object valeur) {
        if (valeur instanceof Number nombre) {
            return nombre.intValue();
        }
        return valeur == null ? null : Integer.valueOf(valeur.toString());
    }

    private static LocalDate date(Object valeur) {
        if (valeur instanceof LocalDate jour) {
            return jour;
        }
        return valeur instanceof java.sql.Date sql ? sql.toLocalDate() : LocalDate.parse(String.valueOf(valeur));
    }
}
