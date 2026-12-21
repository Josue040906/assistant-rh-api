package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.PosteRepository;
import org.junit.jupiter.api.Test;

import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PosteServiceTests {
    private final PosteRepository repository = mock(PosteRepository.class);
    private final PosteService service = new PosteService(repository);

    private static Map<String, Object> poste(int id, int places) {
        return Map.of("id", id, "intitule", "Poste " + id, "nombre_places", places);
    }

    private static Map<String, Object> occupant(int posteId, int agentId, LocalDate droit) {
        Map<String, Object> ligne = new HashMap<>(Map.of("poste_id", posteId, "id", agentId, "nom", "AGENT"));
        ligne.put("depart_annonce", null);
        ligne.put("depart_nature", null);
        ligne.put("retraite_possible", Date.valueOf(droit));
        return ligne;
    }

    @Test
    void unPosteEstLibreCompletOuSeLibereSelonSesPlacesEtSesDeparts() {
        LocalDate loin = LocalDate.now().plusYears(10);
        LocalDate bientot = LocalDate.now().plusMonths(3);
        when(repository.postesAvecPlaces(null, null)).thenReturn(List.of(poste(1, 2), poste(2, 1), poste(3, 1)));
        when(repository.occupants(null, null)).thenReturn(List.of(
                occupant(1, 10, loin), occupant(2, 20, loin), occupant(3, 30, bientot)));

        List<Map<String, Object>> etat = service.etatDesPostes(null, null);

        assertEquals("LIBRE", etat.get(0).get("statut"));
        assertEquals(1, etat.get(0).get("libres"));
        assertEquals("COMPLET", etat.get(1).get("statut"));
        assertEquals("SE_LIBERE", etat.get(2).get("statut"));
        assertEquals(bientot, etat.get(2).get("se_libere_le"));
    }

    private static Map<String, Object> partant(int posteId, int agentId, LocalDate droit, LocalDate annonce, String nature) {
        Map<String, Object> ligne = occupant(posteId, agentId, droit);
        ligne.put("depart_annonce", Date.valueOf(annonce));
        ligne.put("depart_nature", nature);
        return ligne;
    }

    @Test
    void unTitulaireQuiPartParMutationLibereSonPoste() {
        LocalDate loin = LocalDate.now().plusYears(10);
        LocalDate mutation = LocalDate.now().plusMonths(2);
        when(repository.postesAvecPlaces(null, null)).thenReturn(List.of(poste(1, 1), poste(2, 1)));
        when(repository.occupants(null, null)).thenReturn(List.of(
                partant(1, 10, loin, mutation, "DEMANDE_MUTATION"),
                partant(2, 20, loin, mutation.plusMonths(1), "MUTATION_PROGRAMMEE")));

        List<Map<String, Object>> etat = service.etatDesPostes(null, null);

        assertEquals("SE_LIBERE", etat.get(0).get("statut"));
        assertEquals(mutation, etat.get(0).get("se_libere_le"));
        @SuppressWarnings("unchecked")
        Map<String, Object> titulaire = ((List<Map<String, Object>>) etat.get(0).get("occupants")).get(0);
        assertEquals("DEMANDE_MUTATION", titulaire.get("motif_depart"));
        assertEquals("SE_LIBERE", etat.get(1).get("statut"));
    }

    @Test
    void uneMutationApresLeDroitALaRetraiteNeRemplacePasLeDroit() {
        LocalDate droit = LocalDate.now().plusMonths(4);
        when(repository.postesAvecPlaces(null, null)).thenReturn(List.of(poste(1, 1)));
        when(repository.occupants(null, null)).thenReturn(List.of(
                partant(1, 10, droit, droit.plusMonths(3), "MUTATION_PROGRAMMEE")));

        Map<String, Object> poste = service.etatDesPostes(null, null).get(0);

        assertEquals(droit, poste.get("se_libere_le"));
        @SuppressWarnings("unchecked")
        Map<String, Object> titulaire = ((List<Map<String, Object>>) poste.get("occupants")).get(0);
        assertEquals("DROIT_RETRAITE", titulaire.get("motif_depart"));
    }

    @Test
    void uneRetraiteDemandeeApresLeDroitFixeLaDate() {
        LocalDate droit = LocalDate.now().plusMonths(4);
        when(repository.postesAvecPlaces(null, null)).thenReturn(List.of(poste(1, 1)));
        when(repository.occupants(null, null)).thenReturn(List.of(
                partant(1, 10, droit, droit.plusMonths(6), "DEMANDE_RETRAITE")));

        assertEquals(droit.plusMonths(6), service.etatDesPostes(null, null).get(0).get("se_libere_le"));
    }

    @Test
    void unPosteGardeAuMoinsAutantDePlacesQueDOccupants() {
        when(repository.findById(1L)).thenReturn(new HashMap<>(Map.of("id", 1, "nombre_places", 2)));
        when(repository.postesAvecPlaces(null, null)).thenReturn(List.of(poste(1, 2)));
        when(repository.occupants(null, null)).thenReturn(List.of(
                occupant(1, 10, LocalDate.now().plusYears(9)), occupant(1, 11, LocalDate.now().plusYears(9))));

        assertEquals("2 agents occupent ce poste : il lui faut au moins 2 places.",
                assertThrows(IllegalArgumentException.class,
                        () -> service.updatePoste(1L, "Poste", null, 3L, null, 1)).getMessage());
    }

    @Test
    void unPosteDeChefDeDivisionResteDansSaDivision() {
        Map<String, Object> existant = new HashMap<>(Map.of("id", 6, "nombre_places", 1, "service_id", 2,
                "division_id", 3, "dirige_niveau", "DIVISION", "dirige_structure", "Division de la Gestion des Carrières"));
        when(repository.findById(6L)).thenReturn(existant);
        when(repository.serviceDeLaDivision(4L)).thenReturn(Optional.of(2L));

        String message = assertThrows(IllegalArgumentException.class,
                () -> service.updatePoste(6L, "Chef de division", null, 2L, 4L, 1)).getMessage();
        assertTrue(message.contains("Division de la Gestion des Carrières"), message);
    }

    @Test
    void unPosteSEnregistreDansUneDivisionEtPrendSonService() {
        when(repository.serviceDeLaDivision(4L)).thenReturn(Optional.of(2L));

        service.createPoste("Gestionnaire", null, null, 4L, 1);

        verify(repository).create(eq("Gestionnaire"), any(), eq(2L), eq(4L), anyInt());
        assertEquals("La division choisie n'appartient pas au service indiqué.",
                assertThrows(IllegalArgumentException.class,
                        () -> service.createPoste("Gestionnaire", null, 9L, 4L, 1)).getMessage());
    }

    @Test
    void unPosteOccupeNeChangePasDeService() {
        when(repository.findById(1L)).thenReturn(new HashMap<>(Map.of("id", 1, "nombre_places", 1, "service_id", 2)));
        when(repository.occupantsActuels(1L)).thenReturn(1);

        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> service.updatePoste(1L, "Poste", null, 5L, null, 1)).getMessage()
                .startsWith("1 agent occupe ce poste : il ne peut pas changer de service."));
    }
}
