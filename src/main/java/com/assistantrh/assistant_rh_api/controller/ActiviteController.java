package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.model.Activite;
import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.service.ActiviteService;
import com.assistantrh.assistant_rh_api.service.UtilisateurService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/activites")
public class ActiviteController {

    private static final String RESERVE_AU_CHEF =
            "Seul le chef du Service du Personnel peut consulter les activités des autres utilisateurs.";

    private final ActiviteService activiteService;
    private final UtilisateurService utilisateurService;

    public ActiviteController(ActiviteService activiteService, UtilisateurService utilisateurService) {
        this.activiteService = activiteService;
        this.utilisateurService = utilisateurService;
    }

    /**
     * Activités de l'utilisateur connecté, de la plus récente à la plus
     * ancienne. Sans limit, la liste est complète (comportement historique) ;
     * avec limit (1 à 100) et offset, seule la page demandée est renvoyée.
     */
    @GetMapping
    public List<Activite> getMesActivites(
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Integer offset
    ) {
        return activiteService.listerMesActivites(limit, offset);
    }

    /** Les comptes et leur activité : réservé au chef actif. */
    @GetMapping("/utilisateurs")
    public ResponseEntity<?> utilisateurs(
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE) Integer acteurId
    ) {
        if (!estChef(acteurId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", RESERVE_AU_CHEF));
        }
        return ResponseEntity.ok(activiteService.listerUtilisateurs());
    }

    /** Le compte et les activités d'un utilisateur : réservé au chef actif. */
    @GetMapping("/utilisateurs/{utilisateurId:\\d+}")
    public ResponseEntity<?> activitesDe(
            @PathVariable int utilisateurId,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) Integer offset,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE) Integer acteurId
    ) {
        if (!estChef(acteurId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", RESERVE_AU_CHEF));
        }
        return ResponseEntity.ok(activiteService.activitesDe(utilisateurId, limit, offset));
    }

    private boolean estChef(Integer acteurId) {
        return acteurId != null && acteurId > 0 && utilisateurService.estChefActif(acteurId);
    }
}
