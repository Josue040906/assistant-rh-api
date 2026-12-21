package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.service.ReclassementService;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
public class ReclassementController {

    private final ReclassementService reclassementService;
    private final com.assistantrh.assistant_rh_api.service.DecisionProgrammeeService decisions;
    private final com.assistantrh.assistant_rh_api.service.DemandesOuvertes demandesOuvertes;

    public ReclassementController(ReclassementService reclassementService,
                                  com.assistantrh.assistant_rh_api.service.DecisionProgrammeeService decisions,
                                  com.assistantrh.assistant_rh_api.service.DemandesOuvertes demandesOuvertes) {
        this.reclassementService = reclassementService;
        this.decisions = decisions;
        this.demandesOuvertes = demandesOuvertes;
    }

    @GetMapping("/api/carrieres/employes/{id:\\d+}/reclassement")
    public Map<String, Object> proposerReclassement(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer acteurId
    ) {
        return reclassementService.proposer(id, acteurId);
    }

    @PostMapping({
            "/api/employes/{id:\\d+}/reclassement",
            "/api/carrieres/employes/{id:\\d+}/reclassement"
    })
    public Map<String, Object> confirmerReclassement(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer acteurId,
            @RequestBody(required = false) DateEffetRequest request
    ) {
        // Une demande de reclassement en cours passe par sa réponse, jamais une décision en double.
        demandesOuvertes.verifierAucune(id, "RECLASSEMENT");
        String reference = com.assistantrh.assistant_rh_api.service.DecisionSignee.texte(
                request == null ? null : request.signataire());
        return decisions.decider("RECLASSEMENT", id, acteurId, request == null ? null : request.dateEffet(),
                reference, Map.of(),
                () -> reclassementService.confirmer(id, acteurId, decisions.aujourdhui(), reference));
    }

    @GetMapping("/api/carrieres/employes/{id:\\d+}/historique-reclassements")
    public List<Map<String, Object>> obtenirHistorique(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer acteurId
    ) {
        return reclassementService.obtenirHistorique(id, acteurId);
    }

    public record DateEffetRequest(LocalDate dateEffet, String signataire) {
    }
}
