package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.DocumentRhRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DemandesOuvertesTests {

    private final DocumentRhRepository repository = mock(DocumentRhRepository.class);
    private final DemandesOuvertes demandes = new DemandesOuvertes(repository);

    private void ouverte(String typeCode, String reference) {
        when(repository.demandeOuverte(7, typeCode))
                .thenReturn(Optional.of(Map.of("id", 1L, "reference_document", reference, "statut", "CREE")));
    }

    @Test
    void lesOperationsQuiChangentLeGradeSeGelentEntreElles() {
        when(repository.demandeOuverte(anyInt(), anyString())).thenReturn(Optional.empty());
        ouverte("RECLASSEMENT", "DEM-12");

        IllegalArgumentException refus = assertThrows(IllegalArgumentException.class,
                () -> demandes.verifierAucune(7, "AVANCEMENT"));
        assertTrue(refus.getMessage().contains("La demande de reclassement DEM-12"));
        assertThrows(IllegalArgumentException.class, () -> demandes.verifierAucune(7, "TITULARISATION"));
        assertDoesNotThrow(() -> demandes.verifierAucune(7, "MUTATION"));
        assertDoesNotThrow(() -> demandes.verifierAucune(7, "RETRAITE"));
    }

    @Test
    void uneRetraiteEnCoursGeleToutesLesAutresOperations() {
        when(repository.demandeOuverte(anyInt(), anyString())).thenReturn(Optional.empty());
        ouverte("RETRAITE", "DEM-20");

        for (String operation : List.of("AVANCEMENT", "RECLASSEMENT", "TITULARISATION", "MUTATION", "DEPART")) {
            IllegalArgumentException refus = assertThrows(IllegalArgumentException.class,
                    () -> demandes.verifierAucune(7, operation));
            assertTrue(refus.getMessage().contains("met fin à sa carrière"), operation);
        }
    }

    @Test
    void uneMutationEnCoursNeGeleQueLesMutations() {
        when(repository.demandeOuverte(anyInt(), anyString())).thenReturn(Optional.empty());
        ouverte("MUTATION", "DEM-30");

        assertThrows(IllegalArgumentException.class, () -> demandes.verifierAucune(7, "MUTATION"));
        assertDoesNotThrow(() -> demandes.verifierAucune(7, "AVANCEMENT"));
        assertDoesNotThrow(() -> demandes.verifierAucune(7, "RETRAITE"));
        assertEquals(List.of("RETRAITE"), DemandesOuvertes.gelentAussi("MUTATION"));
    }
}
