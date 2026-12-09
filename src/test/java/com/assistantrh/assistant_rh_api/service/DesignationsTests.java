package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.exception.ProfilAgentAmbiguException;
import com.assistantrh.assistant_rh_api.exception.PosteAmbiguException;
import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DesignationsTests {

    private final EmployeRepository employes = mock(EmployeRepository.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final Designations designations = new Designations(employes, jdbc);

    @Test
    void unIdentifiantDonneEstPrisTelQuel() {
        assertEquals(7, designations.agent(7, "n'importe quoi"));
        assertEquals(32L, designations.poste(32L, "n'importe quoi", null));
        verify(employes, never()).findExactProfileMatches(anyString());
    }

    @Test
    void unAgentSeRetrouveParSonNomComplet() {
        when(employes.findExactProfileMatches("Noro RAZAFIMAHATRATRA"))
                .thenReturn(List.of(Map.of("id", 11, "matricule", "M-11", "poste_id", 12)));
        assertEquals(11, designations.agent(null, "Noro RAZAFIMAHATRATRA"));
        assertEquals(12L, designations.posteDuTitulaire("Noro RAZAFIMAHATRATRA"));
    }

    @Test
    void desHomonymesNeSontPasDepartagesAuHasard() {
        when(employes.findExactProfileMatches("Jean RAKOTO"))
                .thenReturn(List.of(Map.of("id", 1, "matricule", "A"), Map.of("id", 2, "matricule", "B")));
        ProfilAgentAmbiguException erreur = assertThrows(ProfilAgentAmbiguException.class,
                () -> designations.agent(null, "Jean RAKOTO"));
        assertEquals(2, erreur.getCandidats().size());
    }

    @Test
    void unAgentInconnuEstRefuseAvecUnMessageClair() {
        when(employes.findExactProfileMatches("Personne")).thenReturn(List.of());
        IllegalArgumentException erreur = assertThrows(IllegalArgumentException.class,
                () -> designations.agent(null, "Personne"));
        assertTrue(erreur.getMessage().contains("matricule"));
    }

    @Test
    void unPosteUniqueSeRetrouveParSonIntitule() {
        when(jdbc.queryForList(argThat((String sql) -> sql != null && sql.contains(" = ")), any(Object[].class)))
                .thenReturn(List.of(Map.of("posteId", 32, "poste", "Juriste", "service", "Service Juridique")));
        assertEquals(32L, designations.poste(null, "Juriste", null));
    }

    @Test
    void unIntituleAmbiguRenvoieLesPostesCandidats() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(
                Map.of("posteId", 1, "poste", "Chef de service", "service", "Service de l'Administration Générale"),
                Map.of("posteId", 5, "poste", "Chef de service", "service", "Service du Personnel")));
        PosteAmbiguException erreur = assertThrows(PosteAmbiguException.class,
                () -> designations.poste(null, "Chef de service", null));
        assertEquals(2, erreur.getCandidats().size());
        assertTrue(erreur.getMessage().contains("service"));
    }

    @Test
    void sansIntituleExactLIntituleQuiLeContientEstCherche() {
        when(jdbc.queryForList(argThat((String sql) -> sql != null && sql.contains(" = ")), any(Object[].class)))
                .thenReturn(List.of());
        when(jdbc.queryForList(argThat((String sql) -> sql != null && sql.contains(" LIKE ")), any(Object[].class)))
                .thenReturn(List.of(Map.of("posteId", 9, "poste", "Chargé de formation", "service", "Formation")));
        assertEquals(9L, designations.poste(null, "formation", null));
    }

    @Test
    void unPosteInconnuEstRefuse() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());
        assertThrows(IllegalArgumentException.class, () -> designations.poste(null, "Astronaute", null));
    }
}
