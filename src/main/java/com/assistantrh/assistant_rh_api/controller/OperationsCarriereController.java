package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.service.ConcurrenceOperations;
import com.assistantrh.assistant_rh_api.service.Designations;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * L'état des opérations de carrière d'un agent : ce qui est engagé (demande
 * ouverte, décision programmée) et ce qui est gelé, avec la raison. La même
 * règle que les refus de l'API ({@link ConcurrenceOperations}) : l'écran et
 * Band'IAkam la montrent avant d'agir, l'API l'applique à chaque action.
 */
@RestController
public class OperationsCarriereController {

    private final ConcurrenceOperations concurrence;
    private final Designations designations;

    public OperationsCarriereController(ConcurrenceOperations concurrence, Designations designations) {
        this.concurrence = concurrence;
        this.designations = designations;
    }

    @GetMapping("/api/carrieres/employes/{id:\\d+}/operations")
    public Map<String, Object> etatsParIdentifiant(@PathVariable Integer id) {
        return reponse(id);
    }

    /** Le même état, l'agent désigné par son identifiant, son matricule ou son nom complet. */
    @GetMapping("/api/carrieres/operations")
    public Map<String, Object> etats(@RequestParam(required = false) Integer agentId,
                                     @RequestParam(required = false) String agent) {
        return reponse(designations.agent(agentId, agent));
    }

    private Map<String, Object> reponse(Integer employeId) {
        Map<String, Object> reponse = new LinkedHashMap<>();
        reponse.put("employeId", employeId);
        reponse.put("operations", concurrence.etats(employeId));
        reponse.put("regles", ConcurrenceOperations.regles());
        return reponse;
    }
}
