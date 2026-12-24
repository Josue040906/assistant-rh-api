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
    private final com.assistantrh.assistant_rh_api.repository.AffectationRepository affectations =
            mock(com.assistantrh.assistant_rh_api.repository.AffectationRepository.class);

    private static com.assistantrh.assistant_rh_api.repository.AffectationRepository.ArriveePrevue andry() {
        return new com.assistantrh.assistant_rh_api.repository.AffectationRepository.ArriveePrevue(
                7, "Andry RAKOTONDRABE", LocalDate.of(2027, 1, 15));
    }

    @Test
    void lesPlacesDUnPosteNeDescendentPasSousLesArriveesPrevues() {
        service.setAffectations(affectations);
        when(repository.findById(85L)).thenReturn(new HashMap<>(Map.of("id", 85, "service_id", 6, "nombre_places", 2)));
        when(affectations.placeManquante(85, 1, null)).thenReturn(Optional.of(
                new com.assistantrh.assistant_rh_api.repository.AffectationRepository.PlaceManquante(andry(), 2)));

        assertEquals("Andry RAKOTONDRABE est attendu sur ce poste le 15/01/2027 : il lui faut au moins 2 places."
                        + " Gardez ces places, ou annulez d'abord son arrivée.",
                assertThrows(IllegalArgumentException.class,
                        () -> service.updatePoste(85L, "Poste P", null, 6L, null, 1)).getMessage());
        verify(repository, org.mockito.Mockito.never()).update(any(), any(), any(), any(), any(), anyInt());
    }

    @Test
    void unAgentNEstPasCandidatAUnPosteDeDeuxNiveauxPlusHaut() {
        service.setAffectations(affectations);
        when(repository.findById(64L)).thenReturn(Map.of("id", 64, "intitule", "Directeur", "service_id", 1));
        when(affectations.empechementDirectionAgent(9, 64)).thenReturn(Optional.empty());
        when(affectations.findActiveByEmployeId(9)).thenReturn(Map.of("poste_id", 8));
        when(affectations.niveauDuPoste(8)).thenReturn(0);
        when(affectations.niveauDuPoste(64)).thenReturn(3);

        assertEquals("Le poste « Directeur » est un poste de directeur. Un agent ne monte que d'un niveau à la fois :"
                        + " au plus chef de division.",
                assertThrows(IllegalArgumentException.class, () -> service.analyserCandidat(64L, 9)).getMessage());
    }

    @Test
    void unStagiaireNEstPasCandidatAUnPosteDeChef() {
        service.setAffectations(affectations);
        when(repository.findById(5L)).thenReturn(Map.of("id", 5, "intitule", "Chef de service", "service_id", 2));
        when(affectations.empechementDirectionAgent(27, 5)).thenReturn(Optional.of("Réservé aux fonctionnaires."));

        assertEquals(Optional.of("Réservé aux fonctionnaires."), service.empechementSuccesseur(5L, 27));
    }

    @Test
    void lePosteDUnResponsableNeSeSupprimePas() {
        when(repository.findById(1L)).thenReturn(Map.of("id", 1, "service_id", 1, "dirige_niveau", "SERVICE",
                "dirige_structure", "Service des Affaires Générales"));

        assertEquals("Ce poste est celui du responsable de « Service des Affaires Générales » : il ne peut pas être"
                        + " supprimé. Retirez d'abord cette désignation.",
                assertThrows(IllegalArgumentException.class, () -> service.deletePoste(1L)).getMessage());
        verify(repository, org.mockito.Mockito.never()).delete(1L);
    }

    @Test
    void unPosteOuUnAgentEstAttenduNeSeSupprimePas() {
        service.setAffectations(affectations);
        when(repository.findById(85L)).thenReturn(Map.of("id", 85, "service_id", 6));
        when(affectations.arriveesPrevues(85, true)).thenReturn(List.of(andry()));

        assertEquals("Andry RAKOTONDRABE est attendu sur ce poste le 15/01/2027 (mutation demandée ou décidée) :"
                        + " annulez d'abord cette mutation.",
                assertThrows(IllegalArgumentException.class, () -> service.deletePoste(85L)).getMessage());
        verify(repository, org.mockito.Mockito.never()).delete(85L);
    }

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
