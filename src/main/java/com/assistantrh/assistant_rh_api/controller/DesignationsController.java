package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.service.CongeService;
import com.assistantrh.assistant_rh_api.service.Designations;
import com.assistantrh.assistant_rh_api.service.DocumentRhService;
import com.assistantrh.assistant_rh_api.service.ExigencePosteService;
import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.service.PosteService;
import com.assistantrh.assistant_rh_api.service.ReclassementService;
import com.assistantrh.assistant_rh_api.service.SimulationCarriereService;
import com.assistantrh.assistant_rh_api.service.TitularisationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Les mêmes consultations que les routes par identifiant, mais où l'agent et le
 * poste peuvent être désignés comme on les nomme : matricule ou nom complet,
 * intitulé du poste et au besoin son service. Les droits et les règles restent
 * ceux des services appelés ; une désignation ambiguë renvoie les candidats (409).
 */
@RestController
public class DesignationsController {

    private final Designations designations;
    private final ExigencePosteService exigences;
    private final PosteService postes;
    private final SimulationCarriereService simulation;
    private final TitularisationService titularisation;
    private final DocumentRhService documents;
    private final ReclassementService reclassement;
    private final CongeService conges;

    public DesignationsController(Designations designations, ExigencePosteService exigences, PosteService postes,
            SimulationCarriereService simulation, TitularisationService titularisation, DocumentRhService documents,
            ReclassementService reclassement, CongeService conges) {
        this.reclassement = reclassement;
        this.conges = conges;
        this.designations = designations;
        this.exigences = exigences;
        this.postes = postes;
        this.simulation = simulation;
        this.titularisation = titularisation;
        this.documents = documents;
    }

    /** Les exigences d'un poste, avec le poste retrouvé. */
    @GetMapping("/api/postes/exigences")
    public Map<String, Object> exigences(@RequestParam(required = false) Long posteId,
            @RequestParam(required = false) String poste, @RequestParam(required = false) String service) {
        Long id = designations.poste(posteId, poste, service);
        return avecPoste(id, "exigences", exigences.lister(id));
    }

    /** Les agents recommandés pour un poste, désigné lui-même ou par son titulaire actuel. */
    @GetMapping("/api/postes/releve")
    public Map<String, Object> candidats(@RequestParam(required = false) Long posteId,
            @RequestParam(required = false) String poste, @RequestParam(required = false) String service,
            @RequestParam(required = false) String titulaire) {
        Long id = posteId == null && (poste == null || poste.isBlank()) && titulaire != null
                ? designations.posteDuTitulaire(titulaire)
                : designations.poste(posteId, poste, service);
        return avecPoste(id, "candidats", postes.candidatsReleve(id));
    }

    /** L'analyse d'un agent précis pour un poste. */
    @GetMapping("/api/postes/releve/agent")
    public Map<String, Object> analyse(@RequestParam(required = false) Long posteId,
            @RequestParam(required = false) String poste, @RequestParam(required = false) String service,
            @RequestParam(required = false) Integer employeId, @RequestParam(required = false) String agent) {
        Long idPoste = designations.poste(posteId, poste, service);
        Integer idAgent = designations.agent(employeId, agent);
        return avecPoste(idPoste, "analyse", postes.analyserCandidat(idPoste, idAgent));
    }

    /** La simulation de carrière d'un agent. */
    @GetMapping("/api/carrieres/simulation")
    public Map<String, Object> simulation(@RequestParam(required = false) Integer agentId,
            @RequestParam(required = false) String agent) {
        return simulation.simuler(designations.agent(agentId, agent));
    }

    /** L'analyse de titularisation d'un agent. */
    @GetMapping("/api/carrieres/titularisation")
    public Map<String, Object> titularisation(@RequestParam(required = false) Integer agentId,
            @RequestParam(required = false) String agent) {
        return titularisation.analyser(designations.agent(agentId, agent));
    }

    /** Le reclassement proposé pour un agent, selon son diplôme le plus élevé (Service du Personnel). */
    @GetMapping("/api/carrieres/reclassement")
    public Map<String, Object> reclassement(@RequestParam(required = false) Integer agentId,
            @RequestParam(required = false) String agent,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE) Integer acteurId) {
        return reclassement.proposer(designations.agent(agentId, agent), acteurId);
    }

    /**
     * Les congés d'un agent : acquis, pris, réservés et solde de l'année, congé en
     * cours, congés de l'année, et l'historique de tous ses congés commencés.
     */
    @GetMapping("/api/carrieres/conges")
    public Map<String, Object> conges(@RequestParam(required = false) Integer agentId,
            @RequestParam(required = false) String agent) {
        Integer id = designations.agent(agentId, agent);
        Map<String, Object> reponse = new LinkedHashMap<>(conges.analyser(id, null));
        reponse.put("historique", conges.historique(id));
        return reponse;
    }

    /** Les documents RH, au besoin ceux d'un agent désigné par son nom ou son matricule. */
    @GetMapping("/api/documents/liste")
    public Map<String, Object> documents(@RequestParam(required = false) String statut,
            @RequestParam(required = false) Integer employeId, @RequestParam(required = false) String agent,
            @RequestParam(required = false) String type, @RequestParam(required = false) LocalDate du,
            @RequestParam(required = false) LocalDate au, @RequestParam(required = false) String archives) {
        Integer id = employeId == null && agent != null && !agent.isBlank()
                ? designations.agent(null, agent) : employeId;
        List<Map<String, Object>> liste = documents.getDocuments(statut, id, type, du, au, archives);
        return Map.of("value", liste, "Count", liste.size());
    }

    private Map<String, Object> avecPoste(Long posteId, String cle, Object resultat) {
        Map<String, Object> reponse = new LinkedHashMap<>();
        reponse.put("poste", designations.descriptionPoste(posteId));
        reponse.put(cle, resultat);
        return reponse;
    }
}
