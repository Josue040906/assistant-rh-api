package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.repository.ActiviteRepository;
import com.assistantrh.assistant_rh_api.service.ActiviteService;
import com.assistantrh.assistant_rh_api.service.UtilisateurService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ActiviteControllerTests {

    private final ActiviteRepository repository = mock(ActiviteRepository.class);
    private final UtilisateurService utilisateurs = mock(UtilisateurService.class);
    private final ActiviteController controller =
            new ActiviteController(new ActiviteService(repository), utilisateurs);

    @Test
    void leChefVoitLesComptesEtLeurActivite() {
        when(utilisateurs.estChefActif(1)).thenReturn(true);
        List<Map<String, Object>> comptes = List.of(Map.of("utilisateur_id", 4, "nombre_activites", 12L));
        when(repository.utilisateursEtActivite()).thenReturn(comptes);

        ResponseEntity<?> reponse = controller.utilisateurs(1);

        assertEquals(200, reponse.getStatusCode().value());
        assertEquals(comptes, reponse.getBody());
    }

    @Test
    void laDerniereActiviteSAfficheALHeureDeSygpers() {
        when(utilisateurs.estChefActif(1)).thenReturn(true);
        java.time.LocalDateTime moment = java.time.LocalDateTime.of(2026, 12, 23, 1, 46);
        when(repository.utilisateursEtActivite()).thenReturn(List.of(
                Map.of("utilisateur_id", 4, "derniere_activite", java.sql.Timestamp.valueOf(moment))));

        ResponseEntity<?> reponse = controller.utilisateurs(1);

        assertEquals(moment, ((List<?>) reponse.getBody()).stream()
                .map(compte -> ((Map<?, ?>) compte).get("derniere_activite")).findFirst().orElseThrow());
    }

    @Test
    void unAgentNeVoitPasLesActivitesDesAutres() {
        when(utilisateurs.estChefActif(2)).thenReturn(false);

        assertEquals(403, controller.utilisateurs(2).getStatusCode().value());
        assertEquals(403, controller.activitesDe(4, null, null, 2).getStatusCode().value());
        verify(repository, never()).utilisateursEtActivite();
        verify(repository, never()).findByActeurId(anyInt(), org.mockito.ArgumentMatchers.any(), anyInt());
    }

    @Test
    void leChefOuvreLesActivitesDUnCompte() {
        when(utilisateurs.estChefActif(1)).thenReturn(true);
        when(repository.utilisateur(4)).thenReturn(List.of(Map.of("utilisateur_id", 4, "email", "agent@exemple.mg")));
        when(repository.findByActeurId(4, 40, 0)).thenReturn(List.of());

        ResponseEntity<?> reponse = controller.activitesDe(4, 40, null, 1);

        assertEquals(200, reponse.getStatusCode().value());
        Map<?, ?> corps = (Map<?, ?>) reponse.getBody();
        assertEquals("agent@exemple.mg", corps.get("email"));
        assertEquals(List.of(), corps.get("activites"));
    }

    @Test
    void unCompteInconnuEstSignale() {
        when(utilisateurs.estChefActif(1)).thenReturn(true);
        when(repository.utilisateur(99)).thenReturn(List.of());

        assertThrows(IllegalArgumentException.class, () -> controller.activitesDe(99, null, null, 1));
    }
}
