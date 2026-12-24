package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.OrganisationRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrganisationServiceTests {

    private final OrganisationRepository repository = mock(OrganisationRepository.class);
    private final com.assistantrh.assistant_rh_api.repository.ResponsableRepository responsables =
            mock(com.assistantrh.assistant_rh_api.repository.ResponsableRepository.class);
    private final OrganisationService service = new OrganisationService(repository, responsables);

    @Test
    void laDirectionGeneraleDonneSonNomEtSonDirecteur() {
        Map<String, Object> dg = new java.util.HashMap<>();
        dg.put("sigle", "DGBF");
        dg.put("organisation", "Direction Générale du Budget et des Finances");
        dg.put("poste_id", 84);
        dg.put("poste", "Directeur Général");
        dg.put("employe_id", 402);
        dg.put("prenom", "Tojo");
        dg.put("nom", "RANDRIANARISOA");
        when(responsables.directeurGeneral()).thenReturn(java.util.Optional.of(dg));

        Map<String, Object> resultat = service.directionGenerale();

        assertEquals("DGBF", resultat.get("sigle"));
        assertEquals("Direction Générale du Budget et des Finances", resultat.get("nom"));
        Map<?, ?> chef = (Map<?, ?>) resultat.get("chef");
        assertEquals("Directeur Général", chef.get("poste"));
        assertEquals(402, ((Map<?, ?>) chef.get("agent")).get("id"));
    }

    @Test
    void listeLesDirectionsDepuisLeRepository() {
        List<Map<String, Object>> directions = List.of(Map.of("id", 1, "nom", "Direction A"));
        when(repository.listerDirections("Finances")).thenReturn(directions);

        Object resultat = service.executer("LIST_DIRECTIONS", null, null, null, "Finances");

        assertSame(directions, resultat);
        verify(repository).listerDirections("Finances");
    }

    @Test
    void exigeUnIdentifiantPourUneDirectionPrecise() {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.executer("GET_DIRECTION", null, null, null, null)
        );
        verifyNoInteractions(repository);
    }

    @Test
    void signaleUneDirectionIntrouvable() {
        when(repository.obtenirDirection(999L)).thenReturn(null);

        assertThrows(
                OrganisationService.RessourceOrganisationIntrouvableException.class,
                () -> service.executer("GET_DIRECTION", 999L, null, null, null)
        );
    }

    @Test
    void lesChefsDUnAgentViennentDesResponsablesDesignes() {
        List<Map<String, Object>> chefs = List.of(Map.of("niveau", "DIVISION", "structure", "Division du Contentieux"));
        when(responsables.chefsDe(42)).thenReturn(chefs);

        assertSame(chefs, service.executer("GET_EMPLOYEE_SUPERVISION", 42L, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> service.executer("GET_EMPLOYEE_SUPERVISION", null, null, null, null));
    }

    @Test
    void lArbreCompteLeDirecteurDansSaDirectionEtLesAgentsDansLeurDivision() {
        when(repository.structureDirections()).thenReturn(List.of(
                new java.util.HashMap<>(Map.of("id", 1, "nom", "Direction A", "responsable_poste_id", 10))));
        when(repository.structureServices()).thenReturn(List.of(
                new java.util.HashMap<>(Map.of("id", 2, "code", "S", "nom", "Service S", "direction_id", 1,
                        "responsable_poste_id", 20))));
        when(repository.structureDivisions()).thenReturn(List.of(
                new java.util.HashMap<>(Map.of("id", 3, "code", "S-D", "nom", "Division D", "service_id", 2,
                        "responsable_poste_id", 30))));
        java.util.function.Function<Object[], Map<String, Object>> poste = valeurs -> {
            Map<String, Object> ligne = new java.util.HashMap<>();
            ligne.put("id", valeurs[0]);
            ligne.put("intitule", valeurs[1]);
            ligne.put("service_id", 2);
            ligne.put("division_id", valeurs[2]);
            ligne.put("nombre_places", valeurs[3]);
            ligne.put("dirige_niveau", valeurs[4]);
            ligne.put("employe_id", valeurs[5]);
            return ligne;
        };
        when(repository.structurePostes()).thenReturn(List.of(
                poste.apply(new Object[]{10, "Directeur", null, 1, "DIRECTION", 100}),
                poste.apply(new Object[]{20, "Chef de service", null, 1, "SERVICE", 200}),
                poste.apply(new Object[]{30, "Chef de division", 3, 1, "DIVISION", null}),
                poste.apply(new Object[]{40, "Juriste", 3, 2, null, 400})));

        Map<String, Object> direction = service.structure().get(0);
        Map<?, ?> serviceS = (Map<?, ?>) ((List<?>) direction.get("services")).get(0);
        Map<?, ?> division = (Map<?, ?>) ((List<?>) serviceS.get("divisions")).get(0);

        assertEquals(3, direction.get("effectif"));
        assertEquals(2, serviceS.get("effectif"));
        assertEquals(1, division.get("effectif"));
        assertEquals(2, division.get("places_libres"));
        assertNull(((Map<?, ?>) division.get("chef")).get("agent"));
        assertEquals(100, ((Map<?, ?>) ((Map<?, ?>) direction.get("chef")).get("agent")).get("id"));
    }

    @Test
    void lesServicesSansDirectionFormentLeGroupeDesServicesNonRattaches() {
        when(repository.structureDirections()).thenReturn(List.of(
                new java.util.HashMap<>(Map.of("id", 1, "nom", "Direction A"))));
        Map<String, Object> communication = new java.util.HashMap<>(Map.of("id", 9, "code", "SCOM",
                "nom", "Service de la Communication"));
        communication.put("direction_id", null);
        when(repository.structureServices()).thenReturn(List.of(communication));
        when(repository.structureDivisions()).thenReturn(List.of());
        when(repository.structurePostes()).thenReturn(List.of());

        List<Map<String, Object>> arbre = service.structure();

        assertEquals(2, arbre.size());
        assertEquals(false, arbre.get(0).get("non_rattache"));
        assertEquals(true, arbre.get(1).get("non_rattache"));
        assertEquals("Services non rattachés", arbre.get(1).get("nom"));
        assertEquals(1, ((List<?>) arbre.get(1).get("services")).size());
        assertTrue(((List<?>) arbre.get(0).get("services")).isEmpty());
    }

    @Test
    void compteLesPostesEnTransmettantLesFiltresDirectionEtService() {
        when(repository.compterPostes(3L, null)).thenReturn(8L);

        Object resultat = service.executer("COUNT_POSTES", null, 3L, null, null);

        assertEquals(8L, ((Map<?, ?>) resultat).get("nombre_postes"));
        verify(repository).compterPostes(3L, null);
    }

    @Test
    void rejetteUneOperationInconnue() {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.executer("UNKNOWN", null, null, null, null)
        );
    }
}
