package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.service.AvancementService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;

@RestController
public class AvancementController {

    private final AvancementService avancementService;
    private final com.assistantrh.assistant_rh_api.service.DemandesOuvertes demandesOuvertes;

    private final com.assistantrh.assistant_rh_api.service.DecisionProgrammeeService decisions;

    public AvancementController(AvancementService avancementService,
                                com.assistantrh.assistant_rh_api.service.DemandesOuvertes demandesOuvertes,
                                com.assistantrh.assistant_rh_api.service.DecisionProgrammeeService decisions) {
        this.avancementService = avancementService;
        this.demandesOuvertes = demandesOuvertes;
        this.decisions = decisions;
    }

    @GetMapping("/api/carrieres/employes/{id:\\d+}/avancement")
    public ResponseEntity<Map<String, Object>> analyserAvancement(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer acteurId
    ) {
        return avancementService.analyser(id, acteurId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/api/carrieres/employes/{id:\\d+}/avancement")
    public Map<String, Object> confirmerAvancement(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer acteurId,
            @RequestBody DateEffetRequest request
    ) {
        demandesOuvertes.verifierAucune(id, "AVANCEMENT");
        String reference = com.assistantrh.assistant_rh_api.service.DecisionSignee.texte(request.signataire());
        return decisions.decider("AVANCEMENT", id, acteurId, request.dateEffet(), reference, Map.of(),
                () -> avancementService.confirmer(id, acteurId, decisions.aujourdhui(), reference));
    }

    /** La date d'effet et le signataire de la décision. */
    public record DateEffetRequest(LocalDate dateEffet, String signataire) {
    }
}
