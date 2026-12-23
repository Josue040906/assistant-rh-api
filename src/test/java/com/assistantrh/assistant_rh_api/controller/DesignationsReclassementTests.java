package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.service.CongeService;
import com.assistantrh.assistant_rh_api.service.Designations;
import com.assistantrh.assistant_rh_api.service.DocumentRhService;
import com.assistantrh.assistant_rh_api.service.ExigencePosteService;
import com.assistantrh.assistant_rh_api.service.PosteService;
import com.assistantrh.assistant_rh_api.service.ReclassementService;
import com.assistantrh.assistant_rh_api.service.SimulationCarriereService;
import com.assistantrh.assistant_rh_api.service.TitularisationService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DesignationsReclassementTests {

    private final Designations designations = mock(Designations.class);
    private final ReclassementService reclassement = mock(ReclassementService.class);
    private final CongeService conges = mock(CongeService.class);
    private final DesignationsController controller = new DesignationsController(designations,
            mock(ExigencePosteService.class), mock(PosteService.class), mock(SimulationCarriereService.class),
            mock(TitularisationService.class), mock(DocumentRhService.class), reclassement, conges);

    @Test
    void consulteLesCongesDUnAgentDesigneParSonNomAvecTousSesConges() {
        when(designations.agent(null, "IM-1234")).thenReturn(7);
        when(conges.analyser(7, null)).thenReturn(Map.of("solde", 12, "annee", 2026));
        List<Map<String, Object>> historique = List.of(Map.of("date_debut", "2026-03-02"));
        when(conges.historique(7)).thenReturn(historique);

        Map<String, Object> reponse = controller.conges(null, "IM-1234");

        assertEquals(12, reponse.get("solde"));
        assertEquals(2026, reponse.get("annee"));
        assertEquals(historique, reponse.get("historique"));
    }

    @Test
    void consulteLeReclassementDUnAgentDesigneParSonNom() {
        when(designations.agent(null, "Faly RAVELOJAONA")).thenReturn(3);
        Map<String, Object> proposition = Map.of("eligible", true);
        // L'utilisateur connecté est transmis : le service vérifie lui-même ses droits.
        when(reclassement.proposer(3, 5)).thenReturn(proposition);

        assertEquals(proposition, controller.reclassement(null, "Faly RAVELOJAONA", 5));
    }
}
