package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.exception.DiplomeDejaEnregistreException;
import com.assistantrh.assistant_rh_api.repository.DiplomeRepository;
import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDate;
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

class DiplomeServiceTests {

    private final DiplomeRepository diplomeRepository = mock(DiplomeRepository.class);
    private final EmployeRepository employeRepository = mock(EmployeRepository.class);
    private final UtilisateurRepository utilisateurRepository =
            mock(UtilisateurRepository.class);
    private final ActiviteService activiteService = mock(ActiviteService.class);
    private final DiplomeService service = new DiplomeService(
            diplomeRepository,
            employeRepository,
            utilisateurRepository,
            activiteService
    );

    @Test
    void ajouteUnDiplomeSansDeclencherDeMiseAJourDeCarriere() {
        LocalDate dateObtention = LocalDate.now().minusYears(1);
        when(employeRepository.findById(9))
                .thenReturn(Optional.of(Map.of("matricule", "AG-9")));
        when(utilisateurRepository.estAgentSpersActif(4)).thenReturn(true);
        when(diplomeRepository.verrouillerEmploye(9)).thenReturn(true);
        when(diplomeRepository.findOffreFormulaire(2, 3, 5))
                .thenReturn(Optional.of(Map.of(
                        "niveau", "Licence",
                        "domaine", "Gestion",
                        "etablissement", "Université"
                )));
        when(diplomeRepository.findMentionFormulaire(6))
                .thenReturn(Optional.of("Bien"));
        when(diplomeRepository.ajouter(
                eq(9), eq(2), eq(3), eq(5),
                eq(java.sql.Date.valueOf(dateObtention)), eq(6), eq(null)
        )).thenReturn(17);

        assertEquals(17, service.ajouterDiplome(
                9, 4, 2, 3, 5, dateObtention, 6, null
        ));

        verify(activiteService).enregistrer(
                eq(4), eq(9), eq("CREATION"), any()
        );
        verify(employeRepository, never()).updateCategorie(any(), any(), any());
    }

    @Test
    void rejetteUneDateDObtentionAnterieureALaNaissance() {
        when(employeRepository.findById(9)).thenReturn(Optional.of(Map.of(
                "matricule", "AG-9", "date_naissance", java.sql.Date.valueOf("2000-12-03"))));
        when(utilisateurRepository.estAgentSpersActif(4)).thenReturn(true);
        when(diplomeRepository.verrouillerEmploye(9)).thenReturn(true);
        when(diplomeRepository.findOffreFormulaire(2, 3, 5)).thenReturn(Optional.of(Map.of("niveau", "Master")));

        IllegalArgumentException refus = assertThrows(IllegalArgumentException.class,
                () -> service.ajouterDiplome(9, 4, 2, 3, 5, LocalDate.of(24, 5, 13), null, null));

        assertEquals("La date d'obtention ne peut pas précéder la date de naissance de l'agent (03/12/2000).",
                refus.getMessage());
        verify(diplomeRepository, never()).ajouter(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void rejetteLaDateFutureAvantTouteEcriture() {
        when(employeRepository.findById(9))
                .thenReturn(Optional.of(Map.of("matricule", "AG-9")));
        when(utilisateurRepository.estAgentSpersActif(4)).thenReturn(true);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.ajouterDiplome(
                        9, 4, 2, 3, 5, LocalDate.now().plusDays(1),
                        null, null
                )
        );
        verify(diplomeRepository, never()).ajouter(
                any(), any(), any(), any(), any(), any(), any()
        );
    }

    @Test
    void refuseUnEtablissementHorsOffrePourLeNiveauEtLeDomaine() {
        when(employeRepository.findById(9))
                .thenReturn(Optional.of(Map.of("matricule", "AG-9")));
        when(utilisateurRepository.estAgentSpersActif(4)).thenReturn(true);
        when(diplomeRepository.verrouillerEmploye(9)).thenReturn(true);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.ajouterDiplome(
                        9, 4, 2, 3, 5, LocalDate.now().minusYears(1),
                        null, null
                )
        );
        verify(diplomeRepository, never()).ajouter(
                any(), any(), any(), any(), any(), any(), any()
        );
    }

    @Test
    void enregistreUneDemandeDEtablissementEnAttenteDeValidation() {
        when(utilisateurRepository.estAgentSpersActif(4)).thenReturn(true);
        when(diplomeRepository.ajouterDemandeEtablissement(
                "Lycée B", "Antananarivo"
        )).thenReturn(1);

        service.demanderAjoutEtablissement(4, "  Lycée B ", " Antananarivo ");

        verify(diplomeRepository).ajouterDemandeEtablissement(
                "Lycée B", "Antananarivo"
        );
    }

    @Test
    void signaleUnDoublonExactSansLeMasquer() {
        LocalDate dateObtention = LocalDate.now().minusYears(1);
        when(employeRepository.findById(9))
                .thenReturn(Optional.of(Map.of("matricule", "AG-9")));
        when(utilisateurRepository.estAgentSpersActif(4)).thenReturn(true);
        when(diplomeRepository.verrouillerEmploye(9)).thenReturn(true);
        when(diplomeRepository.findOffreFormulaire(2, 3, 5))
                .thenReturn(Optional.of(Map.of(
                        "niveau", "Licence",
                        "domaine", "Gestion",
                        "etablissement", "Université"
                )));
        when(diplomeRepository.ajouter(
                any(), any(), any(), any(), any(), any(), any()
        )).thenThrow(new DuplicateKeyException("duplicate"));

        assertThrows(
                DiplomeDejaEnregistreException.class,
                () -> service.ajouterDiplome(
                        9, 4, 2, 3, 5, dateObtention, null, null
                )
        );
        verify(activiteService, never()).enregistrer(
                any(), any(), any(), any()
        );
    }

    @Test
    void leChefValideUnEtablissementProposeEtLeRattacheAUnNiveauEtUnDomaine() {
        when(utilisateurRepository.estChefActif(5)).thenReturn(true);
        when(diplomeRepository.niveauExiste(2)).thenReturn(true);
        when(diplomeRepository.domaineActif(3)).thenReturn(true);
        when(diplomeRepository.validerEtablissement(40, "Institut X", "Toamasina")).thenReturn(1);

        service.validerEtablissement(5, 40, "  Institut X ", "Toamasina", 2, 3);

        verify(diplomeRepository).ajouterOffreFormation(2, 3, 40);
    }

    @Test
    void seulLeChefValideOuRefuseUnEtablissementPropose() {
        when(utilisateurRepository.estChefActif(4)).thenReturn(false);

        assertThrows(com.assistantrh.assistant_rh_api.exception.AccesRefuseException.class,
                () -> service.validerEtablissement(4, 40, "Institut X", null, 2, 3));
        assertThrows(com.assistantrh.assistant_rh_api.exception.AccesRefuseException.class,
                () -> service.refuserEtablissement(4, 40));
        verify(diplomeRepository, never()).supprimerEtablissementAValider(any());
    }

    @Test
    void valider_sansNiveauOuDomaine_ouDejaTraite_estRefuse() {
        when(utilisateurRepository.estChefActif(5)).thenReturn(true);
        when(diplomeRepository.niveauExiste(2)).thenReturn(true);
        when(diplomeRepository.domaineActif(3)).thenReturn(true);

        assertEquals("Choisissez le niveau du diplôme.", assertThrows(IllegalArgumentException.class,
                () -> service.validerEtablissement(5, 40, "Institut X", null, null, 3)).getMessage());
        assertEquals("Choisissez le domaine du diplôme.", assertThrows(IllegalArgumentException.class,
                () -> service.validerEtablissement(5, 40, "Institut X", null, 2, null)).getMessage());
        when(diplomeRepository.validerEtablissement(40, "Institut X", null)).thenReturn(0);
        assertEquals("Cet établissement n'attend plus de validation.", assertThrows(IllegalArgumentException.class,
                () -> service.validerEtablissement(5, 40, "Institut X", null, 2, 3)).getMessage());
        when(diplomeRepository.validerEtablissement(41, "Université A", null)).thenThrow(new DuplicateKeyException("nom"));
        assertEquals("Un autre établissement porte déjà ce nom.", assertThrows(IllegalArgumentException.class,
                () -> service.validerEtablissement(5, 41, "Université A", null, 2, 3)).getMessage());
        verify(diplomeRepository, never()).ajouterOffreFormation(any(), any(), any());
    }

    @Test
    void refuserSupprimeSeulementUnePropositionEnAttente() {
        when(utilisateurRepository.estChefActif(5)).thenReturn(true);
        when(diplomeRepository.findEtablissementsAValider())
                .thenReturn(java.util.List.of(Map.of("id", 40, "nom", "Institut X")));
        when(diplomeRepository.supprimerEtablissementAValider(40)).thenReturn(1);

        service.refuserEtablissement(5, 40);
        assertThrows(IllegalArgumentException.class, () -> service.refuserEtablissement(5, 12));
        verify(diplomeRepository, never()).supprimerEtablissementAValider(12);
    }
}
