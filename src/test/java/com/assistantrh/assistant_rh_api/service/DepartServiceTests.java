package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.DepartRepository;
import com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DepartServiceTests {

    private final DepartRepository repository = mock(DepartRepository.class);
    private final SituationCarriereRepository situations = mock(SituationCarriereRepository.class);
    private final UtilisateurRepository utilisateurs = mock(UtilisateurRepository.class);
    private final ActiviteService activites = mock(ActiviteService.class);
    private final DepartService service = new DepartService(repository, situations, utilisateurs, activites);
    private final LocalDate hier = LocalDate.now().minusDays(1);

    @BeforeEach
    void agentEtActeur() {
        when(utilisateurs.estAgentSpersActif(5)).thenReturn(true);
        when(situations.verrouillerEmploye(30)).thenReturn(true);
        when(repository.departDe(30)).thenReturn(Optional.empty());
        when(repository.dateEmbauche(30)).thenReturn(Optional.of(LocalDate.of(2020, 10, 27)));
    }

    @Test
    void enregistreUnDepartSigneEtLeJournalise() {
        service.enregistrer(30, 5, hier, "demission", "Lova ANDRIANINAY", "Départ volontaire");

        verify(repository).enregistrer(30, hier, "DEMISSION", "Décision signée par Lova ANDRIANINAY",
                "Départ volontaire", 5);
        verify(activites).enregistrer(eq(5), eq(30), eq("DEPART"), anyString());
    }

    @Test
    void laRetraiteGardeSonPropreParcours() {
        String message = assertThrows(IllegalArgumentException.class,
                () -> service.enregistrer(30, 5, hier, "RETRAITE", "Lova", null)).getMessage();
        assertTrue(message.contains("Retraite"), message);
        verify(repository, never()).enregistrer(any(), any(), any(), any(), any(), any());
    }

    @Test
    void refuseSansSignataireUneDateFutureOuAvantLEmbauche() {
        assertThrows(IllegalArgumentException.class, () -> service.enregistrer(30, 5, hier, "DEMISSION", " ", null));
        assertThrows(IllegalArgumentException.class,
                () -> service.enregistrer(30, 5, LocalDate.now().plusDays(1), "DEMISSION", "Lova", null));
        assertThrows(IllegalArgumentException.class,
                () -> service.enregistrer(30, 5, LocalDate.of(2019, 1, 1), "DEMISSION", "Lova", null));
        verify(repository, never()).enregistrer(any(), any(), any(), any(), any(), any());
    }

    @Test
    void unAgentNePartQuUneFois() {
        when(repository.departDe(30)).thenReturn(Optional.of(Map.of("motif", "DEMISSION")));
        assertEquals("Le départ de cet agent est déjà enregistré.", assertThrows(IllegalArgumentException.class,
                () -> service.enregistrer(30, 5, hier, "FIN_CONTRAT", "Lova", null)).getMessage());
    }
}
