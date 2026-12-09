package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.model.ProgressionCarriere;
import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import org.junit.jupiter.api.Test;

import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SituationCarriereServiceTests {

    private final SituationCarriereRepository repository =
            mock(SituationCarriereRepository.class);
    private final SituationCarriereService service =
            new SituationCarriereService(repository);

    @Test
    void analyseUnAvancementVersLeProchainEchelon() {
        when(repository.findSituationActuelle(7))
                .thenReturn(Optional.of(situationActuelle(2, 1)));
        when(repository.findHistorique(7)).thenReturn(List.of());
        when(repository.findEchelonSuivant(3, 1))
                .thenReturn(Optional.of(Map.of(
                        "id", 12,
                        "classe_id", 3,
                        "ordre", 2,
                        "duree_min", 3,
                        "classe_libelle", "1re classe",
                        "classe_ordre", 2
                )));

        Map<String, Object> analyse =
                service.analyserEvolutionCarriere(7).orElseThrow();

        assertEquals("ECHELON", ((Map<?, ?>) analyse.get("evolution")).get("type"));
        assertEquals(12, ((Map<?, ?>) analyse.get("situationSuivante")).get("echelonId"));
        assertEquals(2L, ((Map<?, ?>) analyse.get("ancienneteActuelle")).get("annees"));
        assertEquals(4L, ((Map<?, ?>) analyse.get("ancienneteActuelle")).get("mois"));
        assertEquals(28L, ((Map<?, ?>) analyse.get("ancienneteActuelle")).get("moisTotal"));
        assertEquals(Boolean.TRUE, analyse.get("eligible"));
    }

    @Test
    void lIndiceDuGradeSuivantVientDeLaGrillePourLaCategorieDeLAgent() {
        Map<String, Object> situation = situationActuelle(2, 1);
        situation.put("categorie_id", 4);
        situation.put("indice", 500);
        when(repository.findSituationActuelle(7)).thenReturn(Optional.of(situation));
        when(repository.findHistorique(7)).thenReturn(List.of());
        when(repository.findEchelonSuivant(3, 1))
                .thenReturn(Optional.of(new HashMap<>(Map.of("id", 12, "ordre", 2, "classe_id", 3))));
        when(repository.findIndice(4, 12)).thenReturn(Optional.of(520));

        Map<String, Object> analyse = service.analyserEvolutionCarriere(7).orElseThrow();

        assertEquals(500, ((Map<?, ?>) analyse.get("situationActuelle")).get("indice"));
        assertEquals(520, ((Map<?, ?>) analyse.get("situationSuivante")).get("indice"));
    }

    @Test
    void analyseLeChangementDeClasseQuandIlNExistePasDeProchainEchelon() {
        when(repository.findSituationActuelle(7))
                .thenReturn(Optional.of(situationActuelle(2, 3)));
        when(repository.findHistorique(7)).thenReturn(List.of());
        when(repository.findEchelonSuivant(3, 3))
                .thenReturn(Optional.empty());
        when(repository.findClasseSuivante(3))
                .thenReturn(Optional.of(Map.of(
                        "id", 4,
                        "libelle", "Principale",
                        "ordre", 3
                )));
        when(repository.findPremierEchelon(4))
                .thenReturn(Optional.of(Map.of(
                        "id", 20,
                        "classe_id", 4,
                        "ordre", 1,
                        "duree_min", 2,
                        "classe_libelle", "Principale",
                        "classe_ordre", 3
                )));

        Map<String, Object> analyse =
                service.analyserEvolutionCarriere(7).orElseThrow();

        assertEquals("CLASSE", ((Map<?, ?>) analyse.get("evolution")).get("type"));
        assertEquals("Principale", ((Map<?, ?>) analyse.get("situationSuivante")).get("classeLibelle"));
        assertEquals(1, ((Map<?, ?>) analyse.get("situationSuivante")).get("echelonOrdre"));
    }

    @Test
    void retourneAucuneEvolutionEtEligibiliteIndetermineeSansDureeMinimum() {
        Map<String, Object> situation = situationActuelle(null, 3);
        when(repository.findSituationActuelle(7)).thenReturn(Optional.of(situation));
        when(repository.findHistorique(7)).thenReturn(List.of());
        when(repository.findEchelonSuivant(3, 3)).thenReturn(Optional.empty());
        when(repository.findClasseSuivante(3)).thenReturn(Optional.empty());

        Map<String, Object> analyse =
                service.analyserEvolutionCarriere(7).orElseThrow();

        assertEquals("AUCUNE", ((Map<?, ?>) analyse.get("evolution")).get("type"));
        assertNull(analyse.get("eligible"));
        assertFalse((Boolean) analyse.get("eligibiliteDeterminee"));
    }

    @Test
    void signaleUneSituationActuelleAbsente() {
        when(repository.findSituationActuelle(7)).thenReturn(Optional.empty());

        assertTrue(service.analyserEvolutionCarriere(7).isEmpty());
    }

    @Test
    void retourneUneProgressionTypeePourLaDemandeDavancement() {
        when(repository.findSituationActuelle(7))
                .thenReturn(Optional.of(situationActuelle(2, 1)));
        when(repository.findHistorique(7)).thenReturn(List.of());
        when(repository.findEchelonSuivant(3, 1))
                .thenReturn(Optional.of(Map.of(
                        "id", 12,
                        "classe_id", 3,
                        "ordre", 2,
                        "duree_min", 3,
                        "classe_libelle", "1re classe",
                        "classe_ordre", 2
                )));

        ProgressionCarriere progression =
                service.obtenirProgressionCarriere(7).orElseThrow();

        assertEquals(11, progression.situationActuelle().echelonId());
        assertEquals(1, progression.situationActuelle().echelonOrdre());
        assertEquals(12, progression.situationDemandee().echelonId());
        assertEquals("1re classe", progression.situationDemandee().classeLibelle());
        assertTrue(progression.eligibiliteDeterminee());
        assertEquals(Boolean.TRUE, progression.eligible());
    }

    private Map<String, Object> situationActuelle(
            Integer dureeMin,
            Integer echelonOrdre
    ) {
        Map<String, Object> situation = new HashMap<>();
        situation.put("historique_id", 31);
        situation.put("employe_id", 7);
        situation.put("date_debut", LocalDate.now().minusMonths(28));
        situation.put("echelon_id", 11);
        situation.put("echelon_ordre", echelonOrdre);
        situation.put("duree_min", dureeMin);
        situation.put("classe_id", 3);
        situation.put("classe_libelle", "1re classe");
        situation.put("classe_ordre", 2);
        return situation;
    }
}
