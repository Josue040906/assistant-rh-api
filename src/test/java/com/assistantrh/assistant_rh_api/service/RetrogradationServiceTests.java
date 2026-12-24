package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import com.assistantrh.assistant_rh_api.repository.NotificationRepository;
import com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RetrogradationServiceTests {

    private final SituationCarriereRepository situations = mock(SituationCarriereRepository.class);
    private final EmployeRepository employes = mock(EmployeRepository.class);
    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final ActiviteService activites = mock(ActiviteService.class);
    private final RetrogradationService service = new RetrogradationService(situations, employes, notifications, activites);
    private final LocalDate aujourdhui = LocalDate.now();

    private static Map<String, Object> situation(int historique, int echelon, String code, int indice, LocalDate debut) {
        Map<String, Object> ligne = new HashMap<>();
        ligne.put("historique_id", historique);
        ligne.put("echelon_id", echelon);
        ligne.put("categorie_id", 3);
        ligne.put("grade_code", code);
        ligne.put("indice", indice);
        ligne.put("date_debut", Date.valueOf(debut));
        return ligne;
    }

    @BeforeEach
    void preparer() {
        when(situations.enActivite(25)).thenReturn(true);
        when(situations.findSituationActuelle(25))
                .thenReturn(Optional.of(situation(2187, 3, "3C3E", 610, aujourdhui.minusYears(2))));
        when(situations.findEchelonsInferieurs(3, 3)).thenReturn(List.of(
                Map.of("echelon_id", 2, "code", "3C2E", "indice", 580),
                Map.of("echelon_id", 1, "code", "3C1E", "indice", 550)));
        when(employes.findById(25)).thenReturn(Optional.of(Map.of("prenom", "Tahina", "nom", "RAKOTO")));
    }

    @Test
    void lAvertissementDitLAncienEtLeNouvelEchelonAvecLeursIndices() {
        assertEquals(Optional.of("Tahina RAKOTO descendrait de 3C3E (indice 610) à 3C1E (indice 550) :"
                + " 2 échelons plus bas."), service.avertissement(25, 1));
        assertEquals(Optional.of("Tahina RAKOTO descendrait de 3C3E (indice 610) à 3C2E (indice 580) :"
                + " 1 échelon plus bas."), service.avertissement(25, 2));
    }

    @Test
    void uneRetrogradationDecideeSeDitAuPresentAvecSaDate() {
        assertEquals(Optional.of("Tahina RAKOTO descend de 3C3E (indice 610) à 3C1E (indice 550) à compter du"
                + " 15/01/2027 : 2 échelons plus bas."), service.annonce(25, 1, LocalDate.of(2027, 1, 15)));
    }

    @Test
    void seulUnEchelonPlusBasDuParcoursEstPossible() {
        assertEquals(Optional.of("L'échelon choisi n'est pas plus bas que 3C3E dans le parcours de l'agent."),
                service.empechement(25, 9, aujourdhui));
        assertEquals(Optional.of("Choisissez l'échelon où l'agent descend."), service.empechement(25, null, aujourdhui));
        when(situations.findEchelonsInferieurs(3, 3)).thenReturn(List.of());
        assertEquals(Optional.of("L'agent est déjà au plus bas échelon de son parcours (3C3E)."),
                service.empechement(25, 1, aujourdhui));
    }

    @Test
    void unAgentPartiNeSeRetrogradePas() {
        when(situations.enActivite(25)).thenReturn(false);

        assertEquals(Optional.of("L'agent n'est plus en activité."), service.empechement(25, 1, aujourdhui));
    }

    @Test
    void laRetrogradationFermeLaPeriodeLaVeilleEtOuvreLeNouvelEchelon() {
        when(situations.verrouillerEmploye(25)).thenReturn(true);
        when(situations.fermerSituation(2187, Date.valueOf(aujourdhui.minusDays(1)))).thenReturn(1);
        when(situations.creerSituation(25, 3, 1, Date.valueOf(aujourdhui))).thenReturn(1);
        Map<String, Object> nouvelle = situation(2200, 1, "3C1E", 550, aujourdhui);
        when(situations.findSituationActuelle(25))
                .thenReturn(Optional.of(situation(2187, 3, "3C3E", 610, aujourdhui.minusYears(2))))
                .thenReturn(Optional.of(situation(2187, 3, "3C3E", 610, aujourdhui.minusYears(2))))
                .thenReturn(Optional.of(nouvelle));

        Map<String, Object> resultat = service.appliquer(25, 5, 1, aujourdhui, "Décision signée par X", "Faute grave");

        assertEquals("Rétrogradation enregistrée : l'agent est maintenant 3C1E, indice 550.", resultat.get("message"));
        verify(situations).creerRetrogradation(25, 2187, 2200, Date.valueOf(aujourdhui), "Décision signée par X", "Faute grave");
    }

    @Test
    void uneDateFutureNeSAppliquePasTouteSeule() {
        assertThrows(IllegalArgumentException.class,
                () -> service.appliquer(25, 5, 1, aujourdhui.plusDays(3), "Décision", "Motif"));
        verify(situations, never()).fermerSituation(anyInt(), any());
    }

    @Test
    void leChefDuPersonnelEstPrevenuAvecLeMotif() {
        service.notifier(25, 5, "Tahina descend.", "Faute grave");

        verify(notifications).notifierAvertissement(eq(25), eq(5), eq("Rétrogradation"),
                eq("Tahina descend. Motif : Faute grave"), any());
    }
}
