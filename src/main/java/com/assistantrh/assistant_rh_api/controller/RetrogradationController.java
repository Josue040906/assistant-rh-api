package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.service.DecisionProgrammeeService;
import com.assistantrh.assistant_rh_api.service.DecisionSignee;
import com.assistantrh.assistant_rh_api.service.RetrogradationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** La rétrogradation : une décision signée qui fait descendre l'agent à un échelon plus bas. */
@RestController
public class RetrogradationController {

    private final RetrogradationService retrogradations;
    private final DecisionProgrammeeService decisions;

    public RetrogradationController(RetrogradationService retrogradations, DecisionProgrammeeService decisions) {
        this.retrogradations = retrogradations;
        this.decisions = decisions;
    }

    /** L'échelon actuel et les échelons plus bas possibles, chacun avec son avertissement. */
    @GetMapping("/api/carrieres/employes/{id:\\d+}/retrogradation")
    public ResponseEntity<?> possibilites(@PathVariable Integer id) {
        try {
            return ResponseEntity.ok(retrogradations.possibilites(id));
        } catch (IllegalArgumentException erreur) {
            return ResponseEntity.badRequest().body(Map.of("message", erreur.getMessage()));
        }
    }

    /** Corps : echelonId, dateEffet (AAAA-MM-JJ, aujourd'hui par défaut), signataire, motif (obligatoire). */
    @PostMapping("/api/carrieres/employes/{id:\\d+}/retrogradation")
    public ResponseEntity<?> retrograder(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE) Integer acteurId,
            @RequestBody Map<String, Object> corps
    ) {
        try {
            Integer echelonId = entier(corps.get("echelonId"));
            String motif = texte(corps.get("motif"));
            if (motif == null) {
                throw new IllegalArgumentException("Indiquez le motif de la rétrogradation.");
            }
            if (motif.length() > 1000) {
                throw new IllegalArgumentException("Le motif ne doit pas dépasser 1000 caractères.");
            }
            LocalDate date = corps.get("dateEffet") == null || corps.get("dateEffet").toString().isBlank()
                    ? null : LocalDate.parse(corps.get("dateEffet").toString());
            String reference = DecisionSignee.texte(texte(corps.get("signataire")));
            // Lu avant : appliquée aujourd'hui, la rétrogradation change l'échelon actuel.
            Optional<String> avertissement = retrogradations.annonce(id, echelonId,
                    date == null ? decisions.aujourdhui() : date);
            Map<String, Object> donnees = new HashMap<>();
            donnees.put("echelonId", echelonId);
            donnees.put("motif", motif);
            Map<String, Object> resultat = new LinkedHashMap<>(decisions.decider("RETROGRADATION", id, acteurId, date,
                    reference, donnees, () -> retrogradations.appliquer(id, acteurId, echelonId, decisions.aujourdhui(),
                            reference, motif)));
            avertissement.ifPresent(texte -> {
                resultat.put("avertissement", texte);
                retrogradations.notifier(id, acteurId, texte, motif);
            });
            return ResponseEntity.ok(resultat);
        } catch (IllegalArgumentException | java.time.format.DateTimeParseException erreur) {
            return ResponseEntity.badRequest().body(Map.of("message", erreur.getMessage()));
        }
    }

    private static Integer entier(Object valeur) {
        if (valeur instanceof Number nombre) {
            return nombre.intValue();
        }
        return valeur == null || valeur.toString().isBlank() ? null : Integer.valueOf(valeur.toString());
    }

    private static String texte(Object valeur) {
        return valeur == null || valeur.toString().isBlank() ? null : valeur.toString().strip();
    }
}
