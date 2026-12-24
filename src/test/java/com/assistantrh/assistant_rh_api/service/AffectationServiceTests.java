package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.AffectationRepository;
import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import org.junit.jupiter.api.Test;

import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AffectationServiceTests {

    private final AffectationRepository affectationRepository =
            mock(AffectationRepository.class);
    private final EmployeRepository employeRepository =
            mock(EmployeRepository.class);
    private final ActiviteService activiteService = mock(ActiviteService.class);
    private final PosteService posteService = mock(PosteService.class);
    private final ServiceService serviceService = mock(ServiceService.class);
    private final UtilisateurService utilisateurService = mock(UtilisateurService.class);
    private final AffectationService service = new AffectationService(
            affectationRepository,
            employeRepository,
            activiteService,
            posteService,
            serviceService,
            utilisateurService
    );

    private static final AffectationRepository.PlaceManquante MANQUE = new AffectationRepository.PlaceManquante(
            new AffectationRepository.ArriveePrevue(7, "Andry RAKOTONDRABE", LocalDate.of(2027, 1, 15)), 5);

    private void titulaireDuPoste8() {
        when(affectationRepository.findActiveByEmployeId(9)).thenReturn(Map.of("poste_id", 8, "service_id", 2));
        when(affectationRepository.occupationPoste(8, null))
                .thenReturn(Map.of("intitule", "Gestionnaire de dossiers", "places", 4, "occupes", 4));
    }

    @Test
    void uneMutationQuiMonteDeDeuxNiveauxEstEmpechee() {
        when(affectationRepository.findActiveByEmployeId(9))
                .thenReturn(Map.of("poste_id", 8, "service_id", 2, "date_debut", Date.valueOf("2020-01-01")));
        when(posteService.getPosteById(64L)).thenReturn(Map.of("intitule", "Directeur", "service_id", 1));
        when(affectationRepository.empechementDirectionAgent(9, 64)).thenReturn(Optional.empty());
        when(affectationRepository.niveauDuPoste(8)).thenReturn(0);
        when(affectationRepository.niveauDuPoste(64)).thenReturn(3);

        org.junit.jupiter.api.Assertions.assertEquals(Optional.of("Le poste « Directeur » est un poste de directeur."
                        + " Un agent ne monte que d'un niveau à la fois : au plus chef de division."),
                service.empechementMutation(9, 64, 1, LocalDate.now().plusDays(10)));
    }

    @Test
    void uneMutationQuiFaitDescendreEstSignaleeAuChefDuPersonnel() {
        com.assistantrh.assistant_rh_api.repository.NotificationRepository notifications =
                mock(com.assistantrh.assistant_rh_api.repository.NotificationRepository.class);
        service.setNotifications(notifications);
        when(affectationRepository.findActiveByEmployeId(4)).thenReturn(Map.of("poste_id", 5, "service_id", 2));
        when(posteService.getPosteById(9L)).thenReturn(Map.of("intitule", "Assistant RH", "service_id", 2));
        when(affectationRepository.nomAgent(4)).thenReturn("Lova RAKOTO");
        when(affectationRepository.niveauDuPoste(5)).thenReturn(2);
        when(affectationRepository.niveauDuPoste(9)).thenReturn(0);

        String avertissement = service.avertissementDescente(4, 9).orElseThrow();
        service.notifierDescente(4, 7, 9, avertissement);

        org.junit.jupiter.api.Assertions.assertEquals("Lova RAKOTO, chef de service, passerait au niveau agent sur le"
                + " poste « Assistant RH » : une descente de 2 niveaux.", avertissement);
        verify(notifications).notifierAvertissement(eq(4), eq(7), eq("Descente de niveau"), eq(avertissement),
                org.mockito.ArgumentMatchers.startsWith("descente:4:9:"));
    }

    @Test
    void annulerUnDepartDontUnAutreAgentAttendLaPlaceEstEmpeche() {
        titulaireDuPoste8();
        when(affectationRepository.placeManquante(8, 4, null)).thenReturn(Optional.empty());
        when(affectationRepository.placeManquante(8, 4, 9)).thenReturn(Optional.of(MANQUE));

        org.junit.jupiter.api.Assertions.assertEquals(Optional.of("Andry RAKOTONDRABE est attendu sur le poste"
                        + " « Gestionnaire de dossiers » le 15/01/2027 et compte sur la place que libère ce départ :"
                        + " annulez d'abord son arrivée."),
                service.empechementAnnulationDepart(9, 24));
    }

    @Test
    void annulerUnDepartNEstPasEmpecheSiLePosteManquaitDejaDePlace() {
        titulaireDuPoste8();
        when(affectationRepository.placeManquante(8, 4, null)).thenReturn(Optional.of(MANQUE));

        org.junit.jupiter.api.Assertions.assertEquals(Optional.empty(), service.empechementAnnulationDepart(9, 24));
    }

    @Test
    void annulerUneMutationVersLeMemePosteNeLibereRien() {
        titulaireDuPoste8();

        org.junit.jupiter.api.Assertions.assertEquals(Optional.empty(), service.empechementAnnulationDepart(9, 8));
        verify(affectationRepository, never()).placeManquante(any(), org.mockito.ArgumentMatchers.anyInt(), any());
    }

    @Test
    void muteUnAgentDansUnAutreService() {
        LocalDate dateEffet = LocalDate.now();
        when(utilisateurService.estAgentSpersActif(7)).thenReturn(true);
        when(employeRepository.verrouillerPourAffectation(9)).thenReturn(true);
        when(employeRepository.findById(9)).thenReturn(Optional.of(Map.of(
                "matricule", "AG-9"
        )));
        when(serviceService.getServiceById(5L))
                .thenReturn(Map.of("nom", "Nouveau service"));
        when(posteService.getPosteById(12L))
                .thenReturn(Map.of("service_id", 5, "intitule", "Nouveau poste"));
        when(affectationRepository.findActiveByEmployeId(9))
                .thenReturn(affectationCourante());
        when(affectationRepository.fermerAffectation(
                eq(21), eq(Date.valueOf(dateEffet.minusDays(1)))
        )).thenReturn(1);
        when(affectationRepository.creer(
                9, 12, 5, Date.valueOf(dateEffet), null, null
        )).thenReturn(1);

        service.modifierAffectation(
                9, 7, 12, 5, dateEffet, null, null
        );

        verify(employeRepository).verrouillerPourAffectation(9);
        // L'ancienne affectation se termine la veille de la nouvelle.
        verify(affectationRepository).fermerAffectation(
                21, Date.valueOf(dateEffet.minusDays(1))
        );
        verify(affectationRepository).creer(
                9, 12, 5, Date.valueOf(dateEffet), null, null
        );
        verify(activiteService).enregistrer(
                eq(7), eq(9), eq("MODIFICATION_AFFECTATION"), any()
        );
    }

    @Test
    void unAgentQuiQuitteLeServiceDuPersonnelPerdSonCompte() {
        LocalDate dateEffet = LocalDate.now();
        when(utilisateurService.estAgentSpersActif(7)).thenReturn(true);
        when(employeRepository.verrouillerPourAffectation(9)).thenReturn(true);
        when(employeRepository.findById(9)).thenReturn(Optional.of(Map.of("matricule", "AG-9")));
        when(serviceService.getServiceById(5L)).thenReturn(Map.of("nom", "Nouveau service"));
        when(posteService.getPosteById(12L)).thenReturn(Map.of("service_id", 5, "intitule", "Nouveau poste"));
        when(affectationRepository.findActiveByEmployeId(9)).thenReturn(affectationCourante());
        when(affectationRepository.fermerAffectation(eq(21), any())).thenReturn(1);
        when(affectationRepository.creer(9, 12, 5, Date.valueOf(dateEffet), null, null)).thenReturn(1);
        when(utilisateurService.fermerCompteHorsServiceDuPersonnel(9)).thenReturn(Optional.of("ag9@mef.local"));

        service.modifierAffectation(9, 7, 12, 5, dateEffet, null, null);

        verify(utilisateurService).fermerCompteHorsServiceDuPersonnel(9);
        verify(activiteService).enregistrer(eq(7), eq(9), eq("MODIFICATION"),
                eq("Fermeture du compte SYGPERS ag9@mef.local : l'agent AG-9 ne fait plus partie du Service du Personnel."));
    }

    @Test
    void lAgentQuiPrendLePostePourLequelIlEtaitPressentiCloLaReleve() {
        LocalDate dateEffet = LocalDate.now();
        com.assistantrh.assistant_rh_api.repository.PlanReleveRepository plans =
                mock(com.assistantrh.assistant_rh_api.repository.PlanReleveRepository.class);
        service.setPlansReleve(plans);
        when(plans.cloreSiPourvu(12, 9)).thenReturn(true);
        when(utilisateurService.estAgentSpersActif(7)).thenReturn(true);
        when(employeRepository.verrouillerPourAffectation(9)).thenReturn(true);
        when(employeRepository.findById(9)).thenReturn(Optional.of(Map.of(
                "matricule", "AG-9"
        )));
        when(serviceService.getServiceById(5L)).thenReturn(Map.of("nom", "Nouveau service"));
        when(posteService.getPosteById(12L)).thenReturn(Map.of("service_id", 5, "intitule", "Nouveau poste"));
        when(affectationRepository.findActiveByEmployeId(9)).thenReturn(affectationCourante());
        when(affectationRepository.fermerAffectation(eq(21), any())).thenReturn(1);
        when(affectationRepository.creer(9, 12, 5, Date.valueOf(dateEffet), null, null)).thenReturn(1);

        service.modifierAffectation(9, 7, 12, 5, dateEffet, null, null);

        verify(plans).cloreSiPourvu(12, 9);
        verify(activiteService).enregistrer(eq(7), eq(9), eq("VALIDATION"),
                eq("Poste attribué : l'agent AG-9 prend le poste Nouveau poste / Nouveau service pour lequel il avait été choisi."));
    }

    @Test
    void refuseLaMutationSiActeurNonAutorise() {
        when(utilisateurService.estAgentSpersActif(7)).thenReturn(false);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.modifierAffectation(
                        9, 7, 12, 5, LocalDate.now(), null, null
                )
        );

        verify(employeRepository, never()).verrouillerPourAffectation(any());
    }

    @Test
    void refuseUnPosteQuiNAppartientPasAuServiceChoisi() {
        when(utilisateurService.estAgentSpersActif(7)).thenReturn(true);
        when(employeRepository.verrouillerPourAffectation(9)).thenReturn(true);
        when(employeRepository.findById(9)).thenReturn(Optional.of(Map.of(
                "matricule", "AG-9"
        )));
        when(serviceService.getServiceById(5L))
                .thenReturn(Map.of("nom", "Nouveau service"));
        when(posteService.getPosteById(12L))
                .thenReturn(Map.of("service_id", 6, "intitule", "Nouveau poste"));

        assertThrows(
                IllegalArgumentException.class,
                () -> service.modifierAffectation(
                        9, 7, 12, 5, LocalDate.now(), null, null
                )
        );

        verify(affectationRepository, never()).fermerAffectation(any(), any());
    }

    @Test
    void refuseUneDateEffetFuture() {
        when(utilisateurService.estAgentSpersActif(7)).thenReturn(true);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.modifierAffectation(
                        9, 7, 12, 5, LocalDate.now().plusDays(1), null, null
                )
        );

        verify(employeRepository, never()).verrouillerPourAffectation(any());
    }

    @Test
    void uneMutationQuiNeChangeRienEstEmpecheeAvecSaRaison() {
        when(affectationRepository.findActiveByEmployeId(9)).thenReturn(affectationCourante());
        when(posteService.getPosteById(3L)).thenReturn(Map.of("service_id", 2));

        org.junit.jupiter.api.Assertions.assertEquals(
                Optional.of("L'agent occupe déjà ce poste dans ce service : rien ne changerait."),
                service.empechementMutation(9, 3, 2, LocalDate.now()));
    }

    @Test
    void uneMutationDateeAvantLeDebutDeLAffectationActuelleEstEmpechee() {
        Map<String, Object> actuelle = affectationCourante();
        actuelle.put("date_debut", LocalDate.of(2026, 11, 17));
        when(affectationRepository.findActiveByEmployeId(9)).thenReturn(actuelle);
        when(posteService.getPosteById(12L)).thenReturn(Map.of("service_id", 5));

        org.junit.jupiter.api.Assertions.assertEquals(
                Optional.of("La date d'effet doit être postérieure au début de l'affectation actuelle (le 17/11/2026)."),
                service.empechementMutation(9, 12, 5, LocalDate.of(2026, 11, 17)));
    }

    @Test
    void uneMutationVersUnAutrePosteEstPossible() {
        when(affectationRepository.findActiveByEmployeId(9)).thenReturn(affectationCourante());
        when(posteService.getPosteById(12L)).thenReturn(Map.of("service_id", 5));

        org.junit.jupiter.api.Assertions.assertEquals(Optional.empty(),
                service.empechementMutation(9, 12, 5, LocalDate.now()));
    }

    private Map<String, Object> affectationCourante() {
        Map<String, Object> current = new HashMap<>();
        current.put("id", 21);
        current.put("poste_id", 3);
        current.put("service_id", 2);
        current.put("date_debut", LocalDate.now().minusYears(1));
        current.put("poste", "Ancien poste");
        current.put("service", "Ancien service");
        return current;
    }
}
