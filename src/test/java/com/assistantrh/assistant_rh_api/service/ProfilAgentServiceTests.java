package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.exception.ProfilAgentAmbiguException;
import com.assistantrh.assistant_rh_api.dto.ProfilAgentPersonnelDto;
import com.assistantrh.assistant_rh_api.repository.DiplomeRepository;
import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProfilAgentServiceTests {
    private final EmployeRepository employeRepository =
            mock(EmployeRepository.class);
    private final SituationCarriereRepository situationCarriereRepository =
            mock(SituationCarriereRepository.class);
    private final DiplomeRepository diplomeRepository =
            mock(DiplomeRepository.class);
    private final SituationCarriereService situationCarriereService =
            mock(SituationCarriereService.class);
    private final UtilisateurRepository utilisateurRepository =
            mock(UtilisateurRepository.class);
    private final ProfilAgentService service = new ProfilAgentService(
            employeRepository,
            situationCarriereRepository,
            diplomeRepository,
            situationCarriereService,
            utilisateurRepository
    );

    @Test
    void neChoisitJamaisUnHomonymeEtRenvoieLesCandidats() {
        when(employeRepository.findExactProfileMatches("Jean RAKOTO")).thenReturn(List.of(
                Map.of("id", 1, "matricule", "FIC-0101", "nom", "RAKOTO", "prenom", "Jean",
                        "telephone", "0340000000"),
                Map.of("id", 2, "matricule", "FIC-0201", "nom", "RAKOTO", "prenom", "Jean")
        ));

        ProfilAgentAmbiguException ambigu = assertThrows(
                ProfilAgentAmbiguException.class,
                () -> service.obtenirProfilAgent("Jean RAKOTO")
        );

        assertEquals(2, ambigu.getCandidats().size());
        assertEquals("FIC-0201", ambigu.getCandidats().get(1).get("matricule"));
        // Seuls les éléments utiles pour départager sont renvoyés.
        assertEquals(false, ambigu.getCandidats().get(0).containsKey("telephone"));
    }

    @Test
    void leProfilDUnAgentPartiDitSonDepartEtSonMotif() {
        when(employeRepository.findExactProfileMatches("SPERS-009")).thenReturn(List.of(
                Map.of("id", 9, "matricule", "SPERS-009", "nom", "RABE", "prenom", "Fidy")));
        when(employeRepository.findById(9)).thenReturn(Optional.of(Map.of(
                "date_depart", Date.valueOf("2026-12-01"), "motif_depart", "DEMISSION")));

        Map<?, ?> situation = (Map<?, ?>) service.obtenirProfilAgent("SPERS-009").orElseThrow()
                .get("situationProfessionnelle");

        assertEquals(false, situation.get("enActivite"));
        assertEquals(Date.valueOf("2026-12-01"), situation.get("dateDepart"));
        assertEquals("démission", situation.get("motifDepart"));
    }

    @Test
    void leProfilDUnAgentEnActiviteNeParlePasDeDepart() {
        when(employeRepository.findExactProfileMatches("SPERS-010")).thenReturn(List.of(
                Map.of("id", 10, "matricule", "SPERS-010", "nom", "RASOA", "prenom", "Mialy")));
        when(employeRepository.findById(10)).thenReturn(Optional.of(Map.of("matricule", "SPERS-010")));

        Map<?, ?> situation = (Map<?, ?>) service.obtenirProfilAgent("SPERS-010").orElseThrow()
                .get("situationProfessionnelle");

        assertEquals(true, situation.get("enActivite"));
        assertEquals(null, situation.get("motifDepart"));
    }

    @Test
    void identiteSansCorrespondanceExacteNeDonneAucunProfil() {
        when(employeRepository.findExactProfileMatches("Jea")).thenReturn(List.of());

        assertEquals(Optional.empty(), service.obtenirProfilAgent("Jea"));
    }

    @Test
    void returnsOnlyTheAuthenticatedAgentsIdentityAndCareerFields() {
        when(utilisateurRepository.estAgentSpersActif(7)).thenReturn(true);
        when(employeRepository.findByUserId(7)).thenReturn(Optional.of(
                Map.ofEntries(
                        Map.entry("id", 19),
                        Map.entry("user_id", 7),
                        Map.entry("matricule", "AG-19"),
                        Map.entry("nom", "RAKOTO"),
                        Map.entry("prenom", "Mialy"),
                        Map.entry("email", "mialy@example.test"),
                        Map.entry("date_embauche", Date.valueOf("2018-04-02")),
                        Map.entry("type_emploi", "Fonctionnaire"),
                        Map.entry("categorie", "A"),
                        Map.entry("corps_libelle", "Administrateur"),
                        Map.entry("poste", "Gestionnaire"),
                        Map.entry("service", "Service du Personnel"),
                        Map.entry("direction", "Administration"),
                        Map.entry("cin", "NE-DOIT-PAS-SORTIR"),
                        Map.entry("telephone", "NE-DOIT-PAS-SORTIR"),
                        Map.entry("adresse", "NE-DOIT-PAS-SORTIR")
                )
        ));
        when(situationCarriereRepository.findHistorique(19)).thenReturn(
                List.of(Map.of(
                        "date_debut", Date.valueOf("2021-01-01"),
                        "date_fin", Date.valueOf("2023-06-30"),
                        "categorie_code", "B",
                        "classe_libelle", "Classe II",
                        "echelon_ordre", 3,
                        "employe_id", 19
                ))
        );

        when(utilisateurRepository.roleDe(7)).thenReturn(java.util.Optional.of("SPERS_CHEF"));

        ProfilAgentPersonnelDto profile = service.obtenirMonProfilAgent(7);

        // Le rôle du compte : Band'IAkam ne propose que les outils permis à ce rôle.
        assertEquals("SPERS_CHEF", profile.role());
        assertEquals("AG-19", profile.matricule());
        assertEquals("RAKOTO", profile.nom());
        assertEquals("Mialy", profile.prenom());
        assertEquals("mialy@example.test", profile.email());
        assertEquals(LocalDate.parse("2018-04-02"), profile.dateEmbauche());
        assertEquals("Service du Personnel", profile.service());
        assertEquals("Administration", profile.direction());
        assertEquals(1, profile.parcoursCarriere().size());
        assertEquals(
                LocalDate.parse("2021-01-01"),
                profile.parcoursCarriere().get(0).dateDebut()
        );
        assertEquals("Classe II", profile.parcoursCarriere().get(0).classe());
        verify(employeRepository).findByUserId(7);
    }

    @Test
    void refusesProfilesForInactiveAccounts() {
        when(utilisateurRepository.estAgentSpersActif(8)).thenReturn(false);

        assertThrows(
                ResponseStatusException.class,
                () -> service.obtenirMonProfilAgent(8)
        );
    }
}
