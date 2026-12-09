package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.exception.TelephoneInvalideException;
import com.assistantrh.assistant_rh_api.exception.CinDejaUtiliseException;
import com.assistantrh.assistant_rh_api.repository.AffectationRepository;
import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import com.assistantrh.assistant_rh_api.repository.LocaliteRepository;
import com.assistantrh.assistant_rh_api.repository.NotificationRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import com.assistantrh.assistant_rh_api.repository.VilleRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmployeServiceTests {

    private final EmployeRepository employeRepository =
            mock(EmployeRepository.class);
    private final AffectationRepository affectationRepository =
            mock(AffectationRepository.class);
    private final ActiviteService activiteService =
            mock(ActiviteService.class);
    private final UtilisateurRepository utilisateurRepository =
            mock(UtilisateurRepository.class);
    private final NotificationRepository notificationRepository =
            mock(NotificationRepository.class);
    private final LocaliteRepository localiteRepository =
            mock(LocaliteRepository.class);
    private final LocaliteService localiteService =
            new LocaliteService(localiteRepository);
    private final TelephoneService telephoneService =
            new TelephoneService("MG");
    private final VilleRepository villeRepository = mock(VilleRepository.class);
    private final VilleService villeService = new VilleService(villeRepository);
    private final com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository situations =
            mock(com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository.class);
    private final EmployeService service = new EmployeService(
            situations,
            employeRepository,
            affectationRepository,
            activiteService,
            utilisateurRepository,
            localiteService,
            telephoneService,
            villeService,
            notificationRepository,
            mock(com.assistantrh.assistant_rh_api.pdf.PhotoAgentStorage.class)
    );

    @Test
    void profilPersonnelPeutConserverSonPropreCin() {
        when(employeRepository.findByUserId(9))
                .thenReturn(Optional.of(Map.of("id", 42, "matricule", "AG-42")));
        when(villeRepository.findName("Ville")).thenReturn(Optional.of("Ville"));
        when(employeRepository.existsByCinAndIdNot("123456789012", 42))
                .thenReturn(false);
        when(employeRepository.update(
                42, "Nom", "Prenom", "F", "Adresse", "123456789012",
                "+261341234567", Date.valueOf(LocalDate.of(1990, 1, 2)), "Ville",
                null, false
        )).thenReturn(1);

        service.modifierProfil(
                9,
                " Nom ",
                " Prenom ",
                "F",
                " 123456789012 ",
                LocalDate.of(1990, 1, 2),
                "Ville",
                "Adresse",
                "034 12 345 67",
                null,
                false
        );

        verify(employeRepository).existsByCinAndIdNot("123456789012", 42);
        verify(activiteService).enregistrer(
                9, 42, "MODIFICATION_PROFIL",
                "Modification des informations personnelles de l'agent AG-42"
        );
    }

    @Test
    void enregistreLocaliteValideeEtTelephoneNormaliseDansLeProfil() {
        when(employeRepository.findByUserId(9))
                .thenReturn(Optional.of(Map.of("id", 42, "matricule", "AG-42")));
        when(localiteRepository.existsSelectableById(500L)).thenReturn(true);
        when(employeRepository.existsByCinAndIdNot("123456789012", 42))
                .thenReturn(false);
        when(employeRepository.update(
                42, "Nom", "Prenom", null, null, "123456789012",
                "+261341234567", null, null, 500L, false
        )).thenReturn(1);

        service.modifierProfil(
                9, "Nom", "Prenom", null, "123456789012",
                null, null, null, "0341234567", 500L, false
        );

        verify(localiteRepository).existsSelectableById(500L);
        verify(employeRepository).update(
                42, "Nom", "Prenom", null, null, "123456789012",
                "+261341234567", null, null, 500L, false
        );
    }

    @Test
    void rejetteUnTelephoneInvalideAvantDeModifierLeProfil() {
        when(employeRepository.findByUserId(9))
                .thenReturn(Optional.of(Map.of("id", 42, "matricule", "AG-42")));

        assertThrows(
                TelephoneInvalideException.class,
                () -> service.modifierProfil(
                        9, "Nom", "Prenom", null, null,
                        null, null, null, "034 1", null, false
                )
        );

        verify(employeRepository, never()).update(
                eq(42), eq("Nom"), eq("Prenom"), eq(null), eq(null),
                eq(null), eq(null), eq(null), eq(null), eq(null), eq(false)
        );
    }

    @Test
    void profilPersonnelRefuseUnCinDejaAttribue() {
        when(employeRepository.findByUserId(9))
                .thenReturn(Optional.of(Map.of("id", 42, "matricule", "AG-42")));
        when(employeRepository.existsByCinAndIdNot("123456789007", 42))
                .thenReturn(true);

        assertThrows(
                CinDejaUtiliseException.class,
                () -> service.modifierProfil(
                        9,
                        "Nom",
                        "Prenom",
                        null,
                        "123456789007",
                        null,
                        null,
                        null,
                        null,
                        null,
                        false
                )
        );

        verify(employeRepository, never()).update(
                eq(42), eq("Nom"), eq("Prenom"), eq(null), eq(null),
                eq("123456789007"), eq(null), eq(null), eq(null), eq(null),
                eq(false)
        );
    }

    @Test
    void agentDuServicePersonnelUtiliseLaMemeValidationCin() {
        when(utilisateurRepository.estAgentSpersActif(3)).thenReturn(true);
        when(employeRepository.findById(42))
                .thenReturn(Optional.of(Map.of("id", 42, "matricule", "AG-42")));
        when(employeRepository.existsByCinAndIdNot("123456789007", 42))
                .thenReturn(true);

        assertThrows(
                CinDejaUtiliseException.class,
                () -> service.modifierEmploye(
                        42, 3, "Nom", "Prenom", null,
                                null, "123456789007", null, null, null, null, false
                )
        );

        verify(employeRepository, never()).update(
                eq(42), eq("Nom"), eq("Prenom"), eq(null), eq(null),
                eq("123456789007"), eq(null), eq(null), eq(null), eq(null),
                eq(false)
        );
    }

    @Test
    void convertitUneCollisionCinEnBaseEnErreurMetier() {
        when(employeRepository.findByUserId(9))
                .thenReturn(Optional.of(Map.of("id", 42, "matricule", "AG-42")));
        when(employeRepository.existsByCinAndIdNot("123456789012", 42))
                .thenReturn(false);
        when(employeRepository.update(
                42, "Nom", "Prenom", null, null, "123456789012",
                null, null, null, null, false
        )).thenThrow(new DuplicateKeyException("unique cin"));

        assertThrows(
                CinDejaUtiliseException.class,
                () -> service.modifierProfil(
                        9, "Nom", "Prenom", null, "123456789012",
                        null, null, null, null, null, false
                )
        );
    }

    @Test
    void accepteUnPrenomAbsentDansLeProfil() {
        when(employeRepository.findByUserId(9))
                .thenReturn(Optional.of(Map.of("id", 42, "matricule", "AG-42")));
        when(employeRepository.update(
                42, "Nom", null, null, null, null,
                null, null, null, null, false
        )).thenReturn(1);

        service.modifierProfil(
                9, "Nom", "   ", null, null,
                null, null, null, null, null, false
        );

        verify(employeRepository).update(
                42, "Nom", null, null, null, null,
                null, null, null, null, false
        );
    }

    @Test
    void refuseUnNomSansDeuxLettresEtUnCinInvalide() {
        when(employeRepository.findByUserId(9))
                .thenReturn(Optional.of(Map.of("id", 42, "matricule", "AG-42")));

        assertThrows(
                IllegalArgumentException.class,
                () -> service.modifierProfil(
                        9, "   ", null, null, null,
                        null, null, null, null, null, false
                )
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> service.modifierProfil(
                        9, "Nom", null, null, "12345",
                        null, null, null, null, null, false
                )
        );

        verify(employeRepository, never()).update(
                eq(42), eq("Nom"), eq(null), eq(null), eq(null),
                eq(null), eq(null), eq(null), eq(null), eq(null), eq(false)
        );
    }

    @Test
    void unNomNeContientQueDesLettresEspacesTraitsDUnionEtApostrophes() {
        when(employeRepository.findByUserId(9))
                .thenReturn(Optional.of(Map.of("id", 42, "matricule", "AG-42")));

        for (String nom : List.of("Rakoto3", "Jean@", "-Rabe", "R2D2")) {
            IllegalArgumentException refus = assertThrows(IllegalArgumentException.class,
                    () -> service.modifierProfil(9, nom, null, null, null,
                            null, null, null, null, null, false));
            assertEquals("Le nom ne peut contenir que des lettres, des espaces, des traits d'union et des apostrophes.",
                    refus.getMessage(), nom);
        }
        verify(employeRepository, never()).update(
                eq(42), any(), any(), any(), any(), any(), any(), any(), any(), any(), eq(false));
    }

    @Test
    void uneAdresseEmailEstVerifieeUniqueEtUneChaineVideLEfface() {
        assertEquals("L'adresse e-mail est invalide (exemple : nom@mef.gov.mg).",
                assertThrows(IllegalArgumentException.class,
                        () -> service.validerEmail("lova@mef", 42)).getMessage());

        when(employeRepository.agentAvecEmail("lova@mef.gov.mg", 42)).thenReturn(Optional.of("SPERS-002"));
        assertEquals("Cette adresse e-mail est déjà celle de l'agent SPERS-002.",
                assertThrows(IllegalArgumentException.class,
                        () -> service.validerEmail(" lova@mef.gov.mg ", 42)).getMessage());

        when(employeRepository.updateEmail(42, null)).thenReturn(1);
        service.enregistrerEmail(42, "  ");
        verify(employeRepository).updateEmail(42, null);

        when(employeRepository.agentAvecEmail("hery@mef.gov.mg", 42)).thenReturn(Optional.empty());
        when(employeRepository.updateEmail(42, "hery@mef.gov.mg")).thenReturn(1);
        service.enregistrerEmail(42, "hery@mef.gov.mg");
        verify(employeRepository).updateEmail(42, "hery@mef.gov.mg");
    }

    @Test
    void refuseUneDateDeNaissanceQuiRendLAgentMineurASonEmbauche() {
        when(employeRepository.findByUserId(9))
                .thenReturn(Optional.of(Map.of("id", 42, "matricule", "AG-42")));
        when(employeRepository.findById(42)).thenReturn(Optional.of(Map.of(
                "id", 42, "date_embauche", java.sql.Date.valueOf(LocalDate.now()), "type_emploi_id", 1)));
        when(employeRepository.ageMinimumEmbauche(1)).thenReturn(Optional.of(18));

        assertThrows(
                IllegalArgumentException.class,
                () -> service.modifierProfil(
                        9, "Nom", null, null, null,
                        LocalDate.now().minusYears(18).plusDays(1),
                        null, null, null, null, false
                )
        );
    }

    @Test
    void creationRefuseUneDateEmbaucheFuturOuAvantLaMajorite() {
        when(utilisateurRepository.estAgentSpersActif(3)).thenReturn(true);
        when(employeRepository.ageMinimumEmbauche(org.mockito.ArgumentMatchers.any())).thenReturn(Optional.of(18));
        LocalDate naissance = LocalDate.now().minusYears(20);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.creerEmploye(
                        3, "AG-1", "Nom", null, null, null, "123456789012",
                        null, naissance, null, LocalDate.now().plusDays(1),
                        1, 1, null, null, null, null, null, null, null
                )
        );
        verify(notificationRepository, never())
                .notifierNouvelAgent(org.mockito.ArgumentMatchers.anyInt(),
                        org.mockito.ArgumentMatchers.anyInt());
        assertThrows(
                IllegalArgumentException.class,
                () -> service.creerEmploye(
                        3, "AG-1", "Nom", null, null, null, "123456789012",
                        null, naissance, null, naissance.plusYears(17),
                        1, 1, null, null, null, null, null, null, null
                )
        );

        // Seule la lecture de l'âge minimum a lieu : aucun agent n'est créé.
        org.mockito.Mockito.verify(employeRepository, org.mockito.Mockito.atMost(2))
                .ageMinimumEmbauche(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verifyNoMoreInteractions(employeRepository);
    }

    @Test
    void notifieLesAgentsSpersApresLaCreationValidee() {
        when(utilisateurRepository.estAgentSpersActif(3)).thenReturn(true);
        when(employeRepository.create(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull()
        )).thenReturn(42);
        when(affectationRepository.creer(
                org.mockito.ArgumentMatchers.eq(42),
                org.mockito.ArgumentMatchers.eq(1),
                org.mockito.ArgumentMatchers.eq(1),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull()
        )).thenReturn(1);

        LocalDate dateNaissance = LocalDate.now().minusYears(30);
        service.creerEmploye(
                3, "AG-42", "Nom Agent", null, null, null, null,
                null, dateNaissance, null, dateNaissance.plusYears(20),
                1, 1, null, null, null, null, null, null, null
        );

        verify(notificationRepository).notifierNouvelAgent(42, 3);
    }

    @Test
    void unTypeDEmploiExigeUnGradeDeDepartDeSonParcours() {
        when(utilisateurRepository.estAgentSpersActif(3)).thenReturn(true);
        LocalDate naissance = LocalDate.now().minusYears(30);
        when(situations.findEchelon(13)).thenReturn(Optional.of(Map.of("grade_code", "3C1E", "type_emploi_id", 1)));

        org.junit.jupiter.api.Assertions.assertEquals(
                "Choisissez le grade de départ de l'agent dans le parcours de son type d'emploi.",
                assertThrows(IllegalArgumentException.class, () -> service.creerEmploye(
                        3, "AG-1", "Nom", null, null, null, "123456789012", null, naissance, null,
                        naissance.plusYears(20), 1, 1, 2, 3, null, null, null, null, null)).getMessage());
        org.junit.jupiter.api.Assertions.assertEquals(
                "Le grade 3C1E n'appartient pas au parcours de ce type d'emploi.",
                assertThrows(IllegalArgumentException.class, () -> service.creerEmploye(
                        3, "AG-1", "Nom", null, null, null, "123456789012", null, naissance, null,
                        naissance.plusYears(20), 1, 1, 2, 3, null, null, null, null, 13)).getMessage());
        // Seule la lecture de l'âge minimum a lieu : aucun agent n'est créé.
        org.mockito.Mockito.verify(employeRepository, org.mockito.Mockito.atMost(2))
                .ageMinimumEmbauche(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verifyNoMoreInteractions(employeRepository);
    }
}
