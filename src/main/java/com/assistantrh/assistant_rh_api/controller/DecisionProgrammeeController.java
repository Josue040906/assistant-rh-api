package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.service.DecisionProgrammeeService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Les décisions de carrière programmées d'un agent, et leur annulation (Service du Personnel). */
@RestController
public class DecisionProgrammeeController {

    private final DecisionProgrammeeService decisions;

    public DecisionProgrammeeController(DecisionProgrammeeService decisions) {
        this.decisions = decisions;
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
