package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.OperationsEngageesRepository;
import org.junit.jupiter.api.Test;

import java.sql.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ConcurrenceOperationsTests {

    private final OperationsEngageesRepository repository = mock(OperationsEngageesRepository.class);
    private final ConcurrenceOperations concurrence = new ConcurrenceOperations(repository);

    private static Map<String, Object> demande(long id, String operation, String reference, String statut) {
        return Map.of("nature", "DEMANDE", "id", id, "operation", operation, "reference", reference,
                "statut", statut, "date_effet", Date.valueOf("2027-02-01"));
    }

    private static Map<String, Object> programmee(long id, String operation) {
        return Map.of("nature", "DECISION", "id", id, "operation", operation, "reference", "Décision signée par X",
                "statut", "PROGRAMMEE", "date_effet", Date.valueOf("2027-03-01"));
    }

    private void engagees(Map<String, Object>... lignes) {
        when(repository.deLAgent(7)).thenReturn(List.of(lignes));
    }

    @Test
    void uneDemandeSurLeGradeGeleLesAutresOperationsSurLeGradeSurTousLesChemins() {
        engagees(demande(12, "AVANCEMENT", "DOC-12", "CREE"));

        for (String operation : List.of("RECLASSEMENT", "TITULARISATION")) {
            String attendu = "La demande d'avancement DOC-12 est en cours pour cet agent : elle change aussi son grade"
                    + " et gèle cette opération. Traitez-la ou annulez-la d'abord.";
            assertEquals(Optional.of(attendu), concurrence.pourDecision(7, operation), operation);
            assertEquals(Optional.of(attendu), concurrence.pourDemande(7, operation, null), operation);
        }
        for (String libre : List.of("MUTATION", "RETRAITE", "DEPART", "CONGE")) {
            assertEquals(Optional.empty(), concurrence.pourDecision(7, libre), libre);
            assertEquals(Optional.empty(), concurrence.pourDemande(7, libre, null), libre);
        }
    }

    @Test
    void uneDecisionProgrammeeGeleCommeUneDemande() {
        engagees(programmee(3, "AVANCEMENT"));

        assertEquals(Optional.of("L'avancement d'échelon de cet agent est programmé au 01/03/2027 : il change aussi"
                        + " son grade et gèle cette opération. Attendez qu'il s'applique ou annulez la décision"
                        + " programmée d'abord."),
                concurrence.pourDemande(7, "RECLASSEMENT", null));
        assertTrue(concurrence.pourDecision(7, "TITULARISATION").isPresent());
        // Une demande déjà enregistrée reste gelée par une décision programmée, quelle que soit leur ancienneté.
        assertTrue(concurrence.pourDemande(7, "RECLASSEMENT", 1L).isPresent());
    }

    @Test
    void uneFinDeCarriereEngageeGeleToutesLesAutresOperations() {
        engagees(demande(20, "RETRAITE", "DOC-20", "ACCEPTE"));
        for (String operation : List.of("AVANCEMENT", "RECLASSEMENT", "TITULARISATION", "MUTATION", "CONGE")) {
            assertTrue(concurrence.pourDemande(7, operation, null).orElseThrow().contains("met fin à sa carrière"),
                    operation);
        }

        engagees(programmee(4, "DEPART"));
        assertTrue(concurrence.pourDecision(7, "MUTATION").orElseThrow().contains("met fin à sa carrière"));
        // Retraite et autre départ sont une même fin de carrière : jamais deux à la fois.
        assertTrue(concurrence.pourDecision(7, "RETRAITE").orElseThrow()
                .startsWith("Le départ de cet agent est déjà programmé au 01/03/2027"));
    }

    @Test
    void uneMutationNeGeleQueLesMutationsEtUnCongeNeGeleRien() {
        engagees(demande(30, "MUTATION", "DOC-30", "CREE"), demande(31, "CONGE", "DOC-31", "ACCEPTE"));

        assertTrue(concurrence.pourDemande(7, "MUTATION", null).isPresent());
        for (String libre : List.of("AVANCEMENT", "RECLASSEMENT", "TITULARISATION", "RETRAITE", "DEPART")) {
            assertEquals(Optional.empty(), concurrence.pourDecision(7, libre), libre);
        }
        // Deux congés ne se jugent que par leurs jours (DemandeApplicabiliteService).
        assertEquals(Optional.empty(), concurrence.pourDemande(7, "CONGE", null));
    }

    @Test
    void laMemeOperationSePoursuitParCeQuiEstDejaEngage() {
        engagees(demande(12, "RECLASSEMENT", "DOC-12", "ACCEPTE"));

        assertEquals(Optional.of("La demande DOC-12 est acceptée pour cette opération : appliquez-la."
                        + " Si elle ne vaut plus, annulez-la d'abord."),
                concurrence.pourDecision(7, "RECLASSEMENT"));
        assertEquals(Optional.of("La demande DOC-12 est déjà en cours pour cette opération : traitez-la ou annulez-la."),
                concurrence.pourDemande(7, "RECLASSEMENT", null));
        // La demande elle-même ne se gèle pas à sa réponse ni à son application.
        assertEquals(Optional.empty(), concurrence.pourDemande(7, "RECLASSEMENT", 12L));
    }

    @Test
    void laPlusAncienneVautEntreDeuxDemandesIncompatibles() {
        engagees(demande(5, "AVANCEMENT", "DOC-5", "ACCEPTE"), demande(9, "RECLASSEMENT", "DOC-9", "CREE"));

        assertEquals(Optional.empty(), concurrence.pourDemande(7, "AVANCEMENT", 5L));
        assertTrue(concurrence.pourDemande(7, "RECLASSEMENT", 9L).orElseThrow().contains("DOC-5"));
    }

    @Test
    void lEtatSuitLaMemeRegleQueLesRefus() {
        engagees(demande(5, "RECLASSEMENT", "DOC-5", "CREE"), demande(9, "AVANCEMENT", "DOC-9", "CREE"));

        Map<String, Map<String, Object>> etats = new java.util.HashMap<>();
        concurrence.etats(7).forEach(etat -> etats.put(String.valueOf(etat.get("operation")), etat));

        // Le reclassement, plus ancien, vaut : il n'est pas gelé ; l'avancement, plus récent, l'est.
        assertNull(etats.get("RECLASSEMENT").get("gel"));
        assertEquals("RECLASSEMENT", ((Map<?, ?>) etats.get("AVANCEMENT").get("gel")).get("operation"));
    }

    @Test
    void sansRienDEngageToutEstLibre() {
        engagees();
        for (String operation : ConcurrenceOperations.OPERATIONS) {
            assertEquals(Optional.empty(), concurrence.pourDecision(7, operation), operation);
            assertEquals(Optional.empty(), concurrence.pourDemande(7, operation, null), operation);
        }
    }

    @Test
    void lEtatDeChaqueOperationDitCeQuiEstEngageEtCeQuiGele() {
        engagees(demande(12, "AVANCEMENT", "DOC-12", "CREE"));

        Map<String, Map<String, Object>> etats = new java.util.HashMap<>();
        concurrence.etats(7).forEach(etat -> etats.put(String.valueOf(etat.get("operation")), etat));

        assertEquals("DOC-12", ((Map<?, ?>) etats.get("AVANCEMENT").get("engagement")).get("reference"));
        assertNull(etats.get("AVANCEMENT").get("gel"));
        Map<?, ?> gel = (Map<?, ?>) etats.get("RECLASSEMENT").get("gel");
        assertEquals("AVANCEMENT", gel.get("operation"));
        assertTrue(String.valueOf(gel.get("raison")).contains("change aussi son grade"));
        assertNull(etats.get("MUTATION").get("gel"));
        assertNull(etats.get("CONGE").get("gel"));
    }

    @Test
    void laRegleSeLitDansLesTables() {
        Map<String, Object> grade = ConcurrenceOperations.regles().stream()
                .filter(regle -> "RECLASSEMENT".equals(regle.get("operation"))).findFirst().orElseThrow();
        assertEquals(List.of("AVANCEMENT", "RECLASSEMENT", "TITULARISATION"), grade.get("gele"));
        Map<String, Object> conge = ConcurrenceOperations.regles().stream()
                .filter(regle -> "CONGE".equals(regle.get("operation"))).findFirst().orElseThrow();
        assertEquals(List.of(), conge.get("gele"));
        Map<String, Object> retraite = ConcurrenceOperations.regles().stream()
                .filter(regle -> "RETRAITE".equals(regle.get("operation"))).findFirst().orElseThrow();
        assertEquals(ConcurrenceOperations.OPERATIONS, retraite.get("gele"));
    }
}
