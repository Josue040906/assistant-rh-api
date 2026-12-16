package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TitularisationServiceTests {

    private final SituationCarriereRepository situations = mock(SituationCarriereRepository.class);
    private final EmployeRepository employes = mock(EmployeRepository.class);
    private final TitularisationService service = new TitularisationService(situations, employes,
            mock(UtilisateurRepository.class), mock(ActiviteService.class));

    private final Map<String, Object> grade = Map.of("echelon_id", 40, "code", "A1", "indice", 600);

    @BeforeEach
    void preparer() {
        Map<String, Object> agent = new HashMap<>();
        agent.put("type_emploi", "Stagiaire");
        when(employes.findById(42)).thenReturn(Optional.of(agent));
        when(situations.findGradesDuParcours("FONCTIONNAIRE", 3)).thenReturn(List.of(grade));
    }

    private void stageCommenceLe(LocalDate debut) {
        Map<String, Object> situation = new HashMap<>();
        situation.put("categorie_id", 3);
        situation.put("indice", 550);
        situation.put("date_debut", debut);
        situation.put("duree_min", 1);
        situation.put("grade_code", "STG");
        when(situations.findSituationActuelle(42)).thenReturn(Optional.of(situation));
    }

    @Test
    void avantLaFinDuStageLaTitularisationEstProgrammablePourLeJourOuIlSAcheve() {
        LocalDate debut = LocalDate.now().minusMonths(6);
        stageCommenceLe(debut);

        Map<String, Object> analyse = service.analyser(42);

        assertFalse((Boolean) analyse.get("possible"));
        Map<?, ?> programmable = (Map<?, ?>) analyse.get("programmable");
        assertEquals(debut.plusYears(1), programmable.get("des"));
        assertEquals(grade, programmable.get("suggestion"));
    }

    @Test
    void aLaFinDuStageElleEstPossibleSansProgrammation() {
        stageCommenceLe(LocalDate.now().minusYears(2));

        Map<String, Object> analyse = service.analyser(42);

        assertTrue((Boolean) analyse.get("possible"));
        assertNull(analyse.get("programmable"));
    }
}
