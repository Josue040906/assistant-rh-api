package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.DecisionProgrammeeRepository;
import com.assistantrh.assistant_rh_api.repository.DepartRepository;
import com.assistantrh.assistant_rh_api.repository.DocumentRhRepository;
import com.assistantrh.assistant_rh_api.repository.RetraiteRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DecisionProgrammeeServiceTests {

    private final DecisionProgrammeeRepository repository = mock(DecisionProgrammeeRepository.class);
    private final UtilisateurRepository utilisateurs = mock(UtilisateurRepository.class);
    private final DocumentRhRepository documents = mock(DocumentRhRepository.class);
    private final RetraiteRepository retraites = mock(RetraiteRepository.class);
    private final DepartRepository departs = mock(DepartRepository.class);
    private final ActiviteService activites = mock(ActiviteService.class);
    private final AvancementService avancements = mock(AvancementService.class);
    private final TitularisationService titularisations = mock(TitularisationService.class);
    private final ReclassementService reclassements = mock(ReclassementService.class);
    private final AffectationService affectations = mock(AffectationService.class);
    private final RetraiteService retraiteService = mock(RetraiteService.class);
    private final DepartService departService = mock(DepartService.class);
    private final DocumentCycleService cycle = mock(DocumentCycleService.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final com.assistantrh.assistant_rh_api.repository.OperationsEngageesRepository engagees =
            mock(com.assistantrh.assistant_rh_api.repository.OperationsEngageesRepository.class);

    private final DecisionProgrammeeService service = new DecisionProgrammeeService(repository, utilisateurs,
            documents, retraites, departs, activites, avancements, titularisations, reclassements, affectations,
            retraiteService, departService, cycle, new ConcurrenceOperations(engagees), transactions,
            "Indian/Antananarivo");

    private final LocalDate aujourdhui = LocalDate.now(ZoneId.of("Indian/Antananarivo"));

    @BeforeEach
    void preparer() {
        when(utilisateurs.estAgentSpersActif(5)).thenReturn(true);
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
    }

    @Test
    void listeLesDecisionsProgrammeesDUnePeriode() {
        LocalDate du = LocalDate.of(2027, 1, 1);
        LocalDate au = LocalDate.of(2027, 3, 31);
        List<Map<String, Object>> liste = List.of(Map.of("id", 4L, "operation", "Avancement d'échelon"));
        when(repository.programmees(null, du, au)).thenReturn(liste);

        assertEquals(liste, service.programmees(null, du, au));
        assertEquals("La fin de la période précède son début.", assertThrows(IllegalArgumentException.class,
                () -> service.programmees(8, au, du)).getMessage());
        verify(repository, never()).programmees(eq(8), any(), any());
    }

    @Test
    void uneDateDEffetPasseeEstRefusee() {
        AtomicBoolean applique = new AtomicBoolean();

        assertTrue(assertThrows(IllegalArgumentException.class, () -> service.decider("AVANCEMENT", 42, 5,
                aujourdhui.minusDays(1), "Décision signée par X", Map.of(), () -> {
                    applique.set(true);
                    return Map.of();
                })).getMessage().startsWith("La date d'effet ne peut pas être passée"));
        assertFalse(applique.get());
        verify(repository, never()).inserer(any(), any(), any(), any(), any(), any());
    }

    @Test
    void uneDecisionDuJourSAppliqueToutDeSuite() {
        Map<String, Object> resultat = service.decider("AVANCEMENT", 42, 5, aujourdhui, "Décision signée par X",
                Map.of(), () -> Map.of("message", "Avancement d'échelon enregistré avec succès."));

        assertEquals("Avancement d'échelon enregistré avec succès.", resultat.get("message"));
        verify(repository, never()).inserer(any(), any(), any(), any(), any(), any());
    }

    @Test
    void uneDecisionFutureEstVerifieePourSonJourPuisProgrammee() {
        LocalDate effet = aujourdhui.plusDays(20);
        when(avancements.empechementAu(42, effet)).thenReturn(Optional.empty());
        when(repository.inserer("AVANCEMENT", 42, effet, "Décision signée par X", Map.of(), 5)).thenReturn(7L);

        Map<String, Object> resultat = service.decider("AVANCEMENT", 42, 5, effet, "Décision signée par X",
                Map.of(), () -> {
                    throw new AssertionError("Une décision future ne s'applique pas tout de suite.");
                });

        assertEquals(true, resultat.get("programmee"));
        assertEquals(7L, resultat.get("decisionId"));
        assertTrue(resultat.get("message").toString().contains("s'appliquera automatiquement"));
    }

    @Test
    void uneDecisionFutureImpossibleCeJourLaNEstPasProgrammee() {
        LocalDate effet = aujourdhui.plusDays(3);
        when(avancements.empechementAu(42, effet))
                .thenReturn(Optional.of("La durée minimale de 24 mois dans l'échelon actuel n'est pas atteinte."));

        assertEquals("La durée minimale de 24 mois dans l'échelon actuel n'est pas atteinte.",
                assertThrows(IllegalArgumentException.class, () -> service.decider("AVANCEMENT", 42, 5, effet,
                        "Décision signée par X", Map.of(), Map::of)).getMessage());
        verify(repository, never()).inserer(any(), any(), any(), any(), any(), any());
    }

    @Test
    void uneSecondeDecisionDeLaMemeOperationEstRefusee() {
        when(engagees.deLAgent(42)).thenReturn(java.util.List.of(Map.of("nature", "DECISION", "id", 3L,
                "operation", "MUTATION", "reference", "Décision signée par Y", "statut", "PROGRAMMEE",
                "date_effet", Date.valueOf(aujourdhui.plusDays(9)))));

        assertTrue(assertThrows(IllegalArgumentException.class, () -> service.decider("MUTATION", 42, 5,
                aujourdhui.plusDays(30), "Décision signée par X", Map.of("posteId", 1, "serviceId", 2), Map::of))
                .getMessage().startsWith("La mutation de cet agent est déjà programmée"));
    }

    @Test
    void unDecesSeConstateEtNePeutPasEtreFutur() {
        assertEquals("Un décès se constate : sa date ne peut pas être future.",
                assertThrows(IllegalArgumentException.class, () -> service.deciderDepart(42, 5,
                        aujourdhui.plusDays(1), "DECES", "Le Directeur", null)).getMessage());

        LocalDate hier = aujourdhui.minusDays(1);
        service.deciderDepart(42, 5, hier, "DECES", "Le Directeur", null);
        verify(departService).enregistrer(42, 5, hier, "DECES", "Le Directeur", null);
    }

    @Test
    void unDetachementEstUneDecisionQuiNePeutPasEtrePassee() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> service.deciderDepart(42, 5,
                aujourdhui.minusDays(1), "DETACHEMENT", "Le Directeur", null)).getMessage()
                .startsWith("La date d'effet ne peut pas être passée"));
        verify(departService, never()).enregistrer(any(), any(), any(), any(), any(), any());
    }

    @Test
    void lEcheanceAppliqueLaDecisionAuNomDeQuiLAProgrammee() {
        LocalDate effet = aujourdhui;
        when(repository.aEcheance(aujourdhui)).thenReturn(List.of(Map.of(
                "id", 7L, "type_code", "AVANCEMENT", "employe_id", 42, "cree_par", 5,
                "date_effet", Date.valueOf(effet), "reference_acte", "Décision signée par X", "donnees", Map.of())));
        when(repository.cloturer(7L, "APPLIQUEE", null, null)).thenReturn(true);

        assertEquals(1, service.appliquerEcheances(aujourdhui));

        verify(avancements).confirmer(42, 5, effet, "Décision signée par X");
        verify(repository).notifierResultat(7L, true, null);
    }

    @Test
    void uneEcheanceImpossibleEstMiseEnEchecEtSignalee() {
        when(repository.aEcheance(aujourdhui)).thenReturn(List.of(Map.of(
                "id", 8L, "type_code", "RETRAITE", "employe_id", 42, "cree_par", 5,
                "date_effet", Date.valueOf(aujourdhui), "reference_acte", "Décision signée par X", "donnees", Map.of())));
        when(retraiteService.prendreRetraite(42, 5, aujourdhui, "Décision signée par X"))
                .thenThrow(new IllegalArgumentException("Cet agent est déjà parti à la retraite."));

        assertEquals(0, service.appliquerEcheances(aujourdhui));

        verify(repository).cloturer(8L, "ECHEC", "Cet agent est déjà parti à la retraite.", null);
        verify(repository).notifierResultat(8L, false, "Cet agent est déjà parti à la retraite.");
        verify(repository, never()).cloturer(eq(8L), eq("APPLIQUEE"), isNull(), isNull());
    }

    @Test
    void uneDemandeAccepteeAEcheanceEstAppliqueeAuNomDeQuiASaisiLaReponse() {
        when(repository.aEcheance(aujourdhui)).thenReturn(List.of());
        when(repository.demandesAEcheance(aujourdhui)).thenReturn(List.of(Map.of("id", 12L, "decision_saisie_par", 5)));

        assertEquals(1, service.appliquerEcheances(aujourdhui));

        verify(cycle).appliquerDocument(12L, 5);
    }

    private Map<String, Object> echeance(long id, String type, int employeId, Map<String, Object> donnees) {
        return Map.of("id", id, "type_code", type, "employe_id", employeId, "cree_par", 5,
                "date_effet", Date.valueOf(aujourdhui), "reference_acte", "Décision signée par X", "donnees", donnees);
    }

    @Test
    void leTitulairePartAvantQueSonSuccesseurArrive() {
        Map<String, Object> poste = Map.of("posteId", 3, "serviceId", 2);
        when(repository.aEcheance(aujourdhui)).thenReturn(List.of(
                echeance(1L, "MUTATION", 43, poste), echeance(2L, "RETRAITE", 42, Map.of())));
        when(repository.demandesAEcheance(aujourdhui)).thenReturn(List.of());
        when(repository.cloturer(org.mockito.ArgumentMatchers.anyLong(), eq("APPLIQUEE"), isNull(), isNull())).thenReturn(true);

        assertEquals(2, service.appliquerEcheances(aujourdhui));

        org.mockito.InOrder ordre = org.mockito.Mockito.inOrder(retraiteService, affectations);
        ordre.verify(retraiteService).prendreRetraite(42, 5, aujourdhui, "Décision signée par X");
        ordre.verify(affectations).modifierAffectation(eq(43), eq(5), eq(3), eq(2), eq(aujourdhui), any(), any());
    }

    @Test
    void uneMutationQuiAttendLaPlaceDUneAutreEstRetenteeLeMemeJour() {
        // 43 va sur le poste 3, que 44 libère en partant sur le poste 4 : 43 échoue d'abord, puis passe.
        when(repository.aEcheance(aujourdhui)).thenReturn(List.of(
                echeance(1L, "MUTATION", 43, Map.of("posteId", 3, "serviceId", 2)),
                echeance(2L, "MUTATION", 44, Map.of("posteId", 4, "serviceId", 2))));
        when(repository.demandesAEcheance(aujourdhui)).thenReturn(List.of());
        when(repository.cloturer(org.mockito.ArgumentMatchers.anyLong(), eq("APPLIQUEE"), isNull(), isNull())).thenReturn(true);
        org.mockito.Mockito.doThrow(new IllegalArgumentException("Le poste « Comptable » est complet (1/1)."))
                .doNothing()
                .when(affectations).modifierAffectation(eq(43), eq(5), eq(3), eq(2), eq(aujourdhui), any(), any());

        assertEquals(2, service.appliquerEcheances(aujourdhui));

        verify(repository, never()).cloturer(eq(1L), eq("ECHEC"), any(), any());
        verify(repository).notifierResultat(1L, true, null);
    }

    @Test
    void uneMutationToujoursImpossibleEstMiseEnEchecUneSeuleFois() {
        when(repository.aEcheance(aujourdhui)).thenReturn(List.of(
                echeance(1L, "MUTATION", 43, Map.of("posteId", 3, "serviceId", 2))));
        when(repository.demandesAEcheance(aujourdhui)).thenReturn(List.of());
        org.mockito.Mockito.doThrow(new IllegalArgumentException("Le poste « Comptable » est complet (1/1)."))
                .when(affectations).modifierAffectation(eq(43), eq(5), eq(3), eq(2), eq(aujourdhui), any(), any());

        assertEquals(0, service.appliquerEcheances(aujourdhui));

        verify(repository).cloturer(1L, "ECHEC", "Le poste « Comptable » est complet (1/1).", null);
        verify(repository).notifierResultat(1L, false, "Le poste « Comptable » est complet (1/1).");
    }

    /** L'échange se joue « pour de vrai » : la place n'est libre qu'à l'intérieur de l'échange. */
    private AtomicBoolean echangeOuvert() {
        AtomicBoolean ouvert = new AtomicBoolean(false);
        org.mockito.Mockito.doAnswer(invocation -> {
            ouvert.set(true);
            try {
                ((Runnable) invocation.getArgument(2)).run();
            } finally {
                ouvert.set(false);
            }
            return null;
        }).when(affectations).appliquerEchange(any(), any(), any());
        return ouvert;
    }

    @Test
    void deuxAgentsEchangentLeursPostesLeMemeJour() {
        // 43 (poste 4) va sur le poste 3 ; 44 (poste 3) va sur le poste 4, par une demande acceptée.
        when(repository.aEcheance(aujourdhui)).thenReturn(List.of(
                echeance(1L, "MUTATION", 43, Map.of("posteId", 3, "serviceId", 2))));
        when(repository.demandesAEcheance(aujourdhui)).thenReturn(List.of(Map.of(
                "id", 12L, "decision_saisie_par", 5, "type_code", "MUTATION", "employe_id", 44, "poste_vise", 4,
                "date_effet", Date.valueOf(aujourdhui))));
        when(affectations.posteActuel(43)).thenReturn(4);
        when(affectations.posteActuel(44)).thenReturn(3);
        when(repository.cloturer(org.mockito.ArgumentMatchers.anyLong(), eq("APPLIQUEE"), isNull(), isNull())).thenReturn(true);
        AtomicBoolean ouvert = echangeOuvert();
        org.mockito.Mockito.doAnswer(invocation -> {
            if (!ouvert.get()) throw new IllegalArgumentException("Le poste « Comptable » est complet (1/1).");
            return null;
        }).when(affectations).modifierAffectation(eq(43), eq(5), eq(3), eq(2), eq(aujourdhui), any(), any());
        org.mockito.Mockito.doAnswer(invocation -> {
            if (!ouvert.get()) throw new IllegalArgumentException("Le poste « Caissier » est complet (1/1).");
            return null;
        }).when(cycle).appliquerDocument(12L, 5);

        assertEquals(2, service.appliquerEcheances(aujourdhui));

        verify(affectations).appliquerEchange(eq(java.util.Set.of(43, 44)), eq(java.util.Set.of(3, 4)), any());
        verify(repository).notifierResultat(1L, true, null);
        verify(repository, never()).cloturer(eq(1L), eq("ECHEC"), any(), any());
        verify(repository, never()).notifierDemandeNonAppliquee(anyLong(), anyString());
    }

    @Test
    void unEchangeImpossibleLaisseLesDeuxAgentsEnPlace() {
        when(repository.aEcheance(aujourdhui)).thenReturn(List.of(
                echeance(1L, "MUTATION", 43, Map.of("posteId", 3, "serviceId", 2)),
                echeance(2L, "MUTATION", 44, Map.of("posteId", 4, "serviceId", 2))));
        when(repository.demandesAEcheance(aujourdhui)).thenReturn(List.of());
        when(affectations.posteActuel(43)).thenReturn(4);
        when(affectations.posteActuel(44)).thenReturn(3);
        org.mockito.Mockito.doThrow(new IllegalArgumentException("Le poste « Comptable » est complet (1/1)."))
                .when(affectations).modifierAffectation(anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), any());
        org.mockito.Mockito.doThrow(new IllegalArgumentException("Le poste « Comptable » compterait 2 titulaires pour 1 place."))
                .when(affectations).appliquerEchange(any(), any(), any());

        assertEquals(0, service.appliquerEcheances(aujourdhui));

        String raison = "Échange de postes impossible : Le poste « Comptable » compterait 2 titulaires pour 1 place.";
        verify(repository).cloturer(1L, "ECHEC", raison, null);
        verify(repository).cloturer(2L, "ECHEC", raison, null);
    }

    @Test
    void desMutationsQuiNeSeCroisentPasNeFormentPasDEchange() {
        when(affectations.posteActuel(43)).thenReturn(4);
        when(affectations.posteActuel(44)).thenReturn(5);
        when(affectations.posteActuel(45)).thenReturn(3);
        List<Map<String, Object>> lignes = List.of(
                echeance(1L, "MUTATION", 43, Map.of("posteId", 3)),
                echeance(2L, "MUTATION", 44, Map.of("posteId", 4)));

        assertEquals(List.of(), service.boucle(lignes.stream().map(this::enEcheance).toList()));

        // 45 quitte le poste 3 pour le 5 : la boucle 43 → 3, 45 → 5, 44 → 4 se referme.
        List<Map<String, Object>> trois = List.of(lignes.get(0), lignes.get(1),
                echeance(3L, "MUTATION", 45, Map.of("posteId", 5)));
        assertEquals(3, service.boucle(trois.stream().map(this::enEcheance).toList()).size());
    }

    private DecisionProgrammeeService.Echeance enEcheance(Map<String, Object> ligne) {
        return new DecisionProgrammeeService.Echeance(true, ligne);
    }

    @Test
    void leDepartProgrammeDontUnAutreAgentAttendLaPlaceNeSAnnulePas() {
        when(repository.trouver(12L)).thenReturn(Optional.of(Map.of("id", 12L, "employe_id", 9, "type_code", "MUTATION",
                "statut", "PROGRAMMEE", "date_effet", Date.valueOf(aujourdhui.plusDays(20)),
                "donnees", Map.of("posteId", 24, "serviceId", 6))));
        when(affectations.empechementAnnulationDepart(9, 24)).thenReturn(Optional.of(
                "Andry RAKOTONDRABE est attendu sur le poste « Gestionnaire de dossiers » le 15/01/2027"
                        + " et compte sur la place que libère ce départ : annulez d'abord son arrivée."));

        assertTrue(assertThrows(IllegalArgumentException.class, () -> service.annuler(12L, 5, "Audit"))
                .getMessage().startsWith("Andry RAKOTONDRABE est attendu"));
        verify(repository, never()).cloturer(anyLong(), anyString(), any(), any());
    }

    @Test
    void unAvancementProgrammeSAnnuleSansRegarderLesPlaces() {
        when(repository.trouver(13L)).thenReturn(Optional.of(Map.of("id", 13L, "employe_id", 9, "type_code", "AVANCEMENT",
                "statut", "PROGRAMMEE", "date_effet", Date.valueOf(aujourdhui.plusDays(20)), "donnees", Map.of())));
        when(repository.cloturer(13L, "ANNULEE", null, 5)).thenReturn(true);

        service.annuler(13L, 5, null);

        verify(affectations, never()).empechementAnnulationDepart(any(), any());
    }
}
