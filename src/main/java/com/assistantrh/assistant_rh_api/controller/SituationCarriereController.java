package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.service.SituationCarriereService;
import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
public class SituationCarriereController {

    private final SituationCarriereService situationCarriereService;
    private final com.assistantrh.assistant_rh_api.service.RetraiteService retraiteService;
    private final com.assistantrh.assistant_rh_api.service.CongeService congeService;
    private final com.assistantrh.assistant_rh_api.service.TitularisationService titularisationService;
    private final com.assistantrh.assistant_rh_api.service.SimulationCarriereService simulationService;
    private final com.assistantrh.assistant_rh_api.service.DemandesOuvertes demandesOuvertes;
    private final com.assistantrh.assistant_rh_api.service.DecisionProgrammeeService decisions;

    public SituationCarriereController(
            SituationCarriereService situationCarriereService,
            com.assistantrh.assistant_rh_api.service.RetraiteService retraiteService,
            com.assistantrh.assistant_rh_api.service.CongeService congeService,
            com.assistantrh.assistant_rh_api.service.TitularisationService titularisationService,
            com.assistantrh.assistant_rh_api.service.SimulationCarriereService simulationService,
            com.assistantrh.assistant_rh_api.service.DemandesOuvertes demandesOuvertes,
            com.assistantrh.assistant_rh_api.service.DecisionProgrammeeService decisions
    ) {
        this.decisions = decisions;
        this.simulationService = simulationService;
        this.demandesOuvertes = demandesOuvertes;
        this.titularisationService = titularisationService;
        this.situationCarriereService = situationCarriereService;
        this.retraiteService = retraiteService;
        this.congeService = congeService;
    }

    @GetMapping("/api/carriere/situation-actuelle")
    public ResponseEntity<Map<String, Object>> obtenirSituationActuelle(
            @RequestParam Integer employeId
    ) {
        return situationCarriereService
                .obtenirSituationActuelle(employeId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /** Les parcours de chaque type d'emploi et leurs grades (lecture seule). */
    @GetMapping("/api/parcours")
    public List<Map<String, Object>> listerGrades() {
        return situationCarriereService.listerGrades();
    }

    /** La grille indiciaire fictive : catégorie × grade → indice. */
    @GetMapping("/api/parcours/grille")
    public List<Map<String, Object>> grilleIndiciaire() {
        return situationCarriereService.grilleIndiciaire();
    }

    /**
     * Simulation indicative de la carrière : passé réel, puis avancements projetés à
     * chaque durée minimale jusqu'à la retraite.
     */
    @GetMapping("/api/carrieres/employes/{id:\\d+}/simulation")
    public ResponseEntity<Map<String, Object>> simulerCarriere(
            @PathVariable Integer id
    ) {
        try {
            return ResponseEntity.ok(simulationService.simuler(id));
        } catch (IllegalArgumentException erreur) {
            return ResponseEntity.badRequest().body(Map.of("message", erreur.getMessage()));
        }
    }

    /** Titularisation : situation actuelle, grades de fonctionnaire avec leur indice, grade proposé. */
    @GetMapping("/api/carrieres/employes/{id:\\d+}/titularisation")
    public ResponseEntity<Map<String, Object>> analyserTitularisation(@PathVariable Integer id) {
        try {
            return ResponseEntity.ok(titularisationService.analyser(id));
        } catch (IllegalArgumentException erreur) {
            return ResponseEntity.badRequest().body(Map.of("message", erreur.getMessage()));
        }
    }

    /** Bouton « Titulariser » : même effet qu'une demande de titularisation appliquée. */
    @PostMapping("/api/carrieres/employes/{id:\\d+}/titularisation")
    public ResponseEntity<Map<String, Object>> titulariser(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE) Integer acteurId,
            @RequestBody Map<String, Object> corps
    ) {
        try {
            LocalDate date = corps.get("dateEffet") == null
                    ? LocalDate.now() : LocalDate.parse(corps.get("dateEffet").toString());
            demandesOuvertes.verifierAucune(id, "TITULARISATION");
            String reference = com.assistantrh.assistant_rh_api.service.DecisionSignee.texte(texte(corps.get("signataire")));
            return ResponseEntity.ok(decisions.decider("TITULARISATION", id, acteurId, date, reference, Map.of(),
                    () -> titularisationService.titulariser(id, acteurId, decisions.aujourdhui(), reference)));
        } catch (IllegalArgumentException | java.time.format.DateTimeParseException erreur) {
            return ResponseEntity.badRequest().body(Map.of("message", erreur.getMessage()));
        }
    }

    private static String texte(Object valeur) {
        return valeur == null ? null : valeur.toString();
    }

    /** Congés : acquis, pris et solde au jour donné, congé en cours, congés de l'année. */
    @GetMapping("/api/carrieres/employes/{id:\\d+}/conges")
    public ResponseEntity<Map<String, Object>> analyserConges(
            @PathVariable Integer id,
            @RequestParam(required = false) LocalDate date
    ) {
        try {
            return ResponseEntity.ok(congeService.analyser(id, date));
        } catch (IllegalArgumentException erreur) {
            return ResponseEntity.badRequest().body(Map.of("message", erreur.getMessage()));
        }
    }

    /** Le premier jour où un congé de cette durée peut commencer ; « jour » est vide s'il n'y en a pas. */
    /** Tous les congés pris par l'agent (commencés ou passés), pour suivre leurs pièces. */
    @GetMapping("/api/carrieres/employes/{id:\\d+}/conges/historique")
    public List<Map<String, Object>> historiqueConges(@PathVariable Integer id) {
        return congeService.historique(id);
    }

    @GetMapping("/api/carrieres/employes/{id:\\d+}/conges/premier-jour")
    public ResponseEntity<Map<String, Object>> premierJourConge(
            @PathVariable Integer id,
            @RequestParam int jours
    ) {
        try {
            Map<String, Object> reponse = new java.util.LinkedHashMap<>();
            reponse.put("jours", jours);
            reponse.put("jour", congeService.premierJourPossible(id, jours).orElse(null));
            return ResponseEntity.ok(reponse);
        } catch (IllegalArgumentException erreur) {
            return ResponseEntity.badRequest().body(Map.of("message", erreur.getMessage()));
        }
    }

    /** Années de service exigées, date à laquelle l'agent les atteint, départ déjà pris. */
    @GetMapping("/api/carrieres/employes/{id:\\d+}/retraite")
    public Map<String, Object> analyserRetraite(@PathVariable Integer id) {
        return retraiteService.analyser(id);
    }

    /** Bouton « Prendre sa retraite » : même effet qu'une demande de retraite appliquée. */
    @PostMapping("/api/carrieres/employes/{id:\\d+}/retraite")
    public ResponseEntity<Map<String, Object>> prendreRetraite(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE) Integer acteurId,
            @RequestBody Map<String, String> corps
    ) {
        try {
            LocalDate date = corps.get("dateEffet") == null ? LocalDate.now() : LocalDate.parse(corps.get("dateEffet"));
            demandesOuvertes.verifierAucune(id, "RETRAITE");
            String reference = com.assistantrh.assistant_rh_api.service.DecisionSignee.texte(corps.get("signataire"));
            return ResponseEntity.ok(decisions.decider("RETRAITE", id, acteurId, date, reference, Map.of(),
                    () -> retraiteService.prendreRetraite(id, acteurId, decisions.aujourdhui(), reference)));
        } catch (IllegalArgumentException | java.time.format.DateTimeParseException erreur) {
            return ResponseEntity.badRequest().body(Map.of("message", erreur.getMessage()));
        }
    }

    @GetMapping("/api/carriere/historique")
    public List<Map<String, Object>> obtenirHistorique(
            @RequestParam Integer employeId
    ) {
        return situationCarriereService.historiqueFormate(employeId);
    }

    @GetMapping("/api/carrieres/employes/{id}/analyse")
    public ResponseEntity<Map<String, Object>> analyserEvolutionCarriere(
            @PathVariable Integer id
    ) {
        return situationCarriereService
                .analyserEvolutionCarriere(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}