package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.AffectationRepository;
import com.assistantrh.assistant_rh_api.repository.DocumentRhRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EchangePostesServiceTests {

    private final DocumentRhService documents = mock(DocumentRhService.class);
    private final DocumentRhRepository types = mock(DocumentRhRepository.class);
    private final AffectationRepository affectations = mock(AffectationRepository.class);
    private final EchangePostesService service = new EchangePostesService(documents, types, affectations);
    private final LocalDate date = LocalDate.now().plusMonths(1);

    @Test
    void chaqueAgentDemandeLePosteDeLAutreALaMemeDate() {
        when(affectations.findActiveByEmployeId(43)).thenReturn(Map.of("poste_id", 4, "service_id", 2));
        when(affectations.findActiveByEmployeId(44)).thenReturn(Map.of("poste_id", 3, "service_id", 7));
        when(types.idTypeDocument("MUTATION")).thenReturn(Optional.of(6));
        doAnswer(invocation -> {
            ((Runnable) invocation.getArgument(1)).run();
            return null;
        }).when(affectations).pendantUnEchange(eq(Set.of(43, 44)), any());

        service.creer(43, 44, date, " ", "Chef du Service du Personnel", 5);

        verify(documents).creerDocumentMetier(6, 43, "Chef du Service du Personnel", Map.of("posteSouhaiteId", 3,
                "serviceSouhaiteId", 7, "dateEffetSouhaitee", date.toString(), "motif", "Échange de postes"), null, 5);
        verify(documents).creerDocumentMetier(6, 44, "Chef du Service du Personnel", Map.of("posteSouhaiteId", 4,
                "serviceSouhaiteId", 2, "dateEffetSouhaitee", date.toString(), "motif", "Échange de postes"), null, 5);
    }

    @Test
    void deuxAgentsDuMemePosteNOntRienAEchanger() {
        when(affectations.findActiveByEmployeId(43)).thenReturn(Map.of("poste_id", 4, "service_id", 2));
        when(affectations.findActiveByEmployeId(44)).thenReturn(Map.of("poste_id", 4, "service_id", 2));

        assertEquals("Les deux agents occupent déjà le même poste : rien à échanger.",
                assertThrows(IllegalArgumentException.class, () -> service.creer(43, 44, date, null, null, 5)).getMessage());
        verify(affectations, never()).pendantUnEchange(any(), any());
    }

    @Test
    void unEchangeSeFaitEntreDeuxPostesDuMemeNiveau() {
        when(affectations.findActiveByEmployeId(4)).thenReturn(Map.of("poste_id", 5, "service_id", 2, "poste", "Chef de service"));
        when(affectations.findActiveByEmployeId(402)).thenReturn(Map.of("poste_id", 64, "service_id", 1, "poste", "Directeur"));
        when(affectations.niveauDuPoste(5)).thenReturn(2);
        when(affectations.niveauDuPoste(64)).thenReturn(3);

        assertEquals("Un échange de postes se fait entre deux postes du même niveau : « Chef de service » est un poste"
                        + " de chef de service, « Directeur » un poste de directeur.",
                assertThrows(IllegalArgumentException.class, () -> service.creer(4, 402, date, null, null, 5)).getMessage());
        verify(affectations, never()).pendantUnEchange(any(), any());
    }

    @Test
    void unAgentNeSEchangePasAvecLuiMeme() {
        assertThrows(IllegalArgumentException.class, () -> service.creer(43, 43, date, null, null, 5));
    }

    @Test
    void unEchangeSeFaitAUneDateAVenir() {
        assertThrows(IllegalArgumentException.class,
                () -> service.creer(43, 44, LocalDate.now().minusDays(1), null, null, 5));
        verify(affectations, never()).pendantUnEchange(any(), any());
    }
}
