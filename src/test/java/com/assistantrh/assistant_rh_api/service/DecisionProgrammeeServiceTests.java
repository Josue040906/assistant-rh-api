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

    private final DecisionProgrammeeService service = new DecisionProgrammeeService(repository, utilisateurs,
            documents, retraites, departs, activites, avancements, titularisations, reclassements, affectations,
            retraiteService, departService, cycle, transactions, "Indian/Antananarivo");

    private final LocalDate aujourdhui = LocalDate.now(ZoneId.of("Indian/Antananarivo"));

    @BeforeEach
    void preparer() {
        when(utilisateurs.estAgentSpersActif(5)).thenReturn(true);
        when(repository.programmee(anyInt(), anyString())).thenReturn(Optional.empty());
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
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
        when(repository.programmee(42, "MUTATION")).thenReturn(Optional.of(Map.of(
                "type_code", "MUTATION", "date_effet", Date.valueOf(aujourdhui.plusDays(9)))));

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
}
