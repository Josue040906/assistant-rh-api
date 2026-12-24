package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.OperationsEngageesRepository;
import org.junit.jupiter.api.Test;

import java.sql.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    private static Map<String, Object> aLaSuite(long id, String operation, String reference, long suiteDe) {
        Map<String, Object> ligne = new java.util.HashMap<>(demande(id, operation, reference, "CREE"));
        ligne.put("date_effet", Date.valueOf("2027-06-01"));
        ligne.put("suite_de", suiteDe);
        return ligne;
    }

    @Test
    void uneDemandeSurLeGradePeutSuivreUneDemandeDUneAutreOperationQuiPrendEffetAvant() {
        engagees(demande(12, "AVANCEMENT", "DOC-12", "ACCEPTE"));

        assertEquals(12L, concurrence.baseDUneSuite(7, "RECLASSEMENT", java.time.LocalDate.of(2027, 3, 1))
                .orElseThrow().id());
        assertEquals(12L, concurrence.baseDUneSuite(7, "TITULARISATION", java.time.LocalDate.of(2027, 2, 2))
                .orElseThrow().id());
        // Pas le même jour ni avant, et jamais deux fois la même opération à la suite.
        assertTrue(concurrence.baseDUneSuite(7, "RECLASSEMENT", java.time.LocalDate.of(2027, 2, 1)).isEmpty());
        assertTrue(concurrence.baseDUneSuite(7, "AVANCEMENT", java.time.LocalDate.of(2027, 6, 1)).isEmpty());
        // Hors du grade, rien à suivre.
        assertTrue(concurrence.baseDUneSuite(7, "MUTATION", java.time.LocalDate.of(2027, 6, 1)).isEmpty());
        // Sa base ne gèle pas la demande à la suite, ni à sa création ni ensuite.
        assertEquals(Optional.empty(), concurrence.pourDemande(7, "RECLASSEMENT", null, 12L));
        assertEquals(Optional.empty(), concurrence.pourDemande(7, "RECLASSEMENT", 30L, 12L));
        assertTrue(concurrence.pourDemande(7, "RECLASSEMENT", 30L).isPresent());
    }

    @Test
    void uneDecisionProgrammeeOuUnSecondGelEmpechentLaSuite() {
        engagees(programmee(3, "AVANCEMENT"));
        assertTrue(concurrence.baseDUneSuite(7, "RECLASSEMENT", java.time.LocalDate.of(2027, 6, 1)).isEmpty());
        assertFalse(concurrence.pourDemande(7, "RECLASSEMENT", null).orElseThrow().contains("à la suite"));

        // Déjà une demande à la suite : une troisième opération sur le grade est gelée par les deux.
        engagees(demande(12, "AVANCEMENT", "DOC-12", "ACCEPTE"), aLaSuite(30, "RECLASSEMENT", "DOC-30", 12));
        assertTrue(concurrence.baseDUneSuite(7, "TITULARISATION", java.time.LocalDate.of(2027, 9, 1)).isEmpty());
        assertFalse(concurrence.pourDemande(7, "TITULARISATION", null).orElseThrow().contains("à la suite"));
    }

    @Test
    void lEtatDesOperationsDitLaSuitePossibleEtLaSuiteEngagee() {
        engagees(demande(12, "AVANCEMENT", "DOC-12", "CREE"));
        Map<String, Map<String, Object>> etats = new java.util.HashMap<>();
        concurrence.etats(7).forEach(etat -> etats.put(String.valueOf(etat.get("operation")), etat));
        Map<?, ?> gel = (Map<?, ?>) etats.get("RECLASSEMENT").get("gel");
        assertEquals(java.time.LocalDate.of(2027, 2, 1), gel.get("suitePossibleApres"));

        engagees(demande(12, "AVANCEMENT", "DOC-12", "CREE"), aLaSuite(30, "RECLASSEMENT", "DOC-30", 12));
        etats.clear();
        concurrence.etats(7).forEach(etat -> etats.put(String.valueOf(etat.get("operation")), etat));
        assertNull(etats.get("RECLASSEMENT").get("gel"));
        assertEquals("DOC-12", ((Map<?, ?>) etats.get("RECLASSEMENT").get("aLaSuiteDe")).get("reference"));
        assertEquals("DOC-30", ((Map<?, ?>) etats.get("RECLASSEMENT").get("engagement")).get("reference"));
        // L'avancement, plus ancien, n'est pas gelé par sa suite.
        assertNull(etats.get("AVANCEMENT").get("gel"));
        assertNull(((Map<?, ?>) etats.get("TITULARISATION").get("gel")).get("suitePossibleApres"));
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
            // Une nouvelle demande apprend qu'elle peut suivre l'avancement, avec une date plus tardive.
            assertEquals(Optional.of(attendu + " Une demande à la suite reste possible, avec une date d'effet"
                    + " après le 01/02/2027."), concurrence.pourDemande(7, operation, null), operation);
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
        assertEquals(List.of("AVANCEMENT", "RECLASSEMENT", "RETROGRADATION", "TITULARISATION"), grade.get("gele"));
        Map<String, Object> conge = ConcurrenceOperations.regles().stream()
                .filter(regle -> "CONGE".equals(regle.get("operation"))).findFirst().orElseThrow();
        assertEquals(List.of(), conge.get("gele"));
        Map<String, Object> retraite = ConcurrenceOperations.regles().stream()
                .filter(regle -> "RETRAITE".equals(regle.get("operation"))).findFirst().orElseThrow();
        assertEquals(ConcurrenceOperations.OPERATIONS, retraite.get("gele"));
    }
}
