package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.service.OrganisationService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/organisation")
public class OrganisationController {

    private final OrganisationService organisationService;

    public OrganisationController(OrganisationService organisationService) {
        this.organisationService = organisationService;
    }

    @GetMapping
    public ResponseEntity<?> consulter(
            @RequestParam String operation,
            @RequestParam(required = false) Long id,
            @RequestParam(required = false) Long directionId,
            @RequestParam(required = false) Long serviceId,
            @RequestParam(required = false) Long divisionId,
            @RequestParam(required = false) String query
    ) {
        try {
            Object resultat = organisationService.executer(
                    operation, id, directionId, serviceId, divisionId, query
            );
            return ResponseEntity.ok(resultat);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (OrganisationService.RessourceOrganisationIntrouvableException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", e.getMessage()));
        } catch (UnsupportedOperationException e) {
            return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED)
                    .body(Map.of("message", e.getMessage()));
        }
    }

    /** La DGBF et son Directeur Général, en haut de l'organigramme. */
    @GetMapping("/direction-generale")
    public Map<String, Object> directionGenerale() {
        return organisationService.directionGenerale();
    }

    /** L'organisation complète : directions, services, divisions, chefs, effectifs et places libres. */
    @GetMapping("/structure")
    public List<Map<String, Object>> structure() {
        return organisationService.structure();
    }
}
