package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.service.DecisionProgrammeeService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Les décisions de carrière programmées d'un agent, et leur annulation (Service du Personnel). */
@RestController
public class DecisionProgrammeeController {

    private final DecisionProgrammeeService decisions;
    private final com.assistantrh.assistant_rh_api.service.Designations designations;

    public DecisionProgrammeeController(DecisionProgrammeeService decisions,
            com.assistantrh.assistant_rh_api.service.Designations designations) {
        this.decisions = decisions;
        this.designations = designations;
    }

    /**
     * Les décisions encore programmées, de tous les agents ou d'un seul (agentId, ou
     * agent : matricule ou nom complet), dont l'effet tombe entre du et au (facultatifs).
     */
    @GetMapping("/api/decisions-programmees")
    public Map<String, Object> programmees(
            @RequestParam(required = false) Integer agentId,
            @RequestParam(required = false) String agent,
            @RequestParam(required = false) java.time.LocalDate du,
            @RequestParam(required = false) java.time.LocalDate au
    ) {
        Integer id = agentId == null && (agent == null || agent.isBlank()) ? null : designations.agent(agentId, agent);
        List<Map<String, Object>> liste = decisions.programmees(id, du, au);
        return Map.of("value", liste, "Count", liste.size());
    }

    @GetMapping("/api/carrieres/employes/{id:\\d+}/decisions-programmees")
    public List<Map<String, Object>> pourAgent(@PathVariable Integer id) {
        return decisions.pourAgent(id);
    }

    @PostMapping("/api/decisions-programmees/{id:\\d+}/annulation")
    public Map<String, Object> annuler(
            @PathVariable Long id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE) Integer acteurId,
            @RequestBody(required = false) Map<String, String> corps
    ) {
        return decisions.annuler(id, acteurId, corps == null ? null : corps.get("motif"));
    }
}
