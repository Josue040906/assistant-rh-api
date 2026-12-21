package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import com.assistantrh.assistant_rh_api.service.PieceJustificativeService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PieceJustificativeControllerTests {
    private final PieceJustificativeService service = mock(PieceJustificativeService.class);
    private final UtilisateurRepository utilisateurs = mock(UtilisateurRepository.class);
    private final PieceJustificativeController controller = new PieceJustificativeController(service, utilisateurs);

    @Test
    void seulLeChefModifieLaListeDesPieces() {
        when(utilisateurs.estChefActif(5)).thenReturn(false);

        ResponseEntity<?> refus = controller.enregistrerListe("AVANCEMENT", 5, Map.of("pieces", List.of()));

        assertEquals(403, refus.getStatusCode().value());
        assertEquals(Map.of("message", "Seul le chef du Service du Personnel modifie la liste des pièces."), refus.getBody());
        verify(service, never()).enregistrerListe(any(), anyList());
    }

    @Test
    void unNomEnDoubleEnBaseDevientUnMessageLisible() {
        when(utilisateurs.estChefActif(1)).thenReturn(true);
        when(service.enregistrerListe(any(), anyList())).thenThrow(new DataIntegrityViolationException("unique"));

        ResponseEntity<?> refus = controller.enregistrerListe("AVANCEMENT", 1, Map.of("pieces", List.of(Map.of("libelle", "A"))));

        assertEquals(400, refus.getStatusCode().value());
        assertEquals(Map.of("message", "Deux pièces de cette opération portent le même nom : renommez-en une."), refus.getBody());
    }
}
