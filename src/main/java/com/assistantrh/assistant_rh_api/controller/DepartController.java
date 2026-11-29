package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.service.DepartService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

/** Enregistrer le départ d'un agent (hors retraite) : compte SPERS actif. */
@RestController
public class DepartController {

    private final DepartService departs;

    public DepartController(DepartService departs) {
        this.departs = departs;
    }

    @PostMapping("/api/employes/{id:\\d+}/depart")
    public Map<String, Object> enregistrer(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE) Integer acteurId,
            @RequestBody DepartRequest requete
    ) {
        return departs.enregistrer(id, acteurId, requete.dateDepart(), requete.motif(), requete.signataire(),
                requete.observation());
    }

    public record DepartRequest(LocalDate dateDepart, String motif, String signataire, String observation) {}
}
