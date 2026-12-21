package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.service.Designations;
import com.assistantrh.assistant_rh_api.service.DocumentRhService;
import com.assistantrh.assistant_rh_api.service.ExigencePosteService;
import com.assistantrh.assistant_rh_api.service.PosteService;
import com.assistantrh.assistant_rh_api.service.ReclassementService;
import com.assistantrh.assistant_rh_api.service.SimulationCarriereService;
import com.assistantrh.assistant_rh_api.service.TitularisationService;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DesignationsReclassementTests {

    private final Designations designations = mock(Designations.class);
    private final ReclassementService reclassement = mock(ReclassementService.class);
    private final DesignationsController controller = new DesignationsController(designations,
            mock(ExigencePosteService.class), mock(PosteService.class), mock(SimulationCarriereService.class),
            mock(TitularisationService.class), mock(DocumentRhService.class), reclassement);

    @Test
    void consulteLeReclassementDUnAgentDesigneParSonNom() {
        when(designations.agent(null, "Faly RAVELOJAONA")).thenReturn(3);
        Map<String, Object> proposition = Map.of("eligible", true);
        // L'utilisateur connecté est transmis : le service vérifie lui-même ses droits.
        when(reclassement.proposer(3, 5)).thenReturn(proposition);

        assertEquals(proposition, controller.reclassement(null, "Faly RAVELOJAONA", 5));
    }
}
