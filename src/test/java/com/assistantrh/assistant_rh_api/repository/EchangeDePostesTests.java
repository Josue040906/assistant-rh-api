package com.assistantrh.assistant_rh_api.repository;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/** Un échange de postes : la place d'un titulaire qui part dans l'échange compte comme libre. */
class EchangeDePostesTests {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final AffectationRepository repository = spy(new AffectationRepository(jdbc));

    private void posteComplet() {
        doReturn(Map.of("intitule", "Comptable", "places", 1, "occupes", 1)).when(repository).occupationPoste(3, 43);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(3), eq(43), any(Integer[].class))).thenReturn(1);
    }

    @Test
    void horsEchangeLePosteResteComplet() {
        posteComplet();

        assertThrows(IllegalArgumentException.class, () -> repository.verifierPlaceLibre(3, 43));
    }

    @Test
    void pendantLEchangeLaPlaceDuPartantEstLibre() {
        posteComplet();

        assertDoesNotThrow(() -> repository.pendantUnEchange(Set.of(43, 44), () -> repository.verifierPlaceLibre(3, 43)));
        // L'échange fini, la règle ordinaire revient.
        assertThrows(IllegalArgumentException.class, () -> repository.verifierPlaceLibre(3, 43));
    }

    @Test
    void apresLEchangeUnPosteEnSurnombreEstRefuse() {
        doReturn(Map.of("intitule", "Comptable", "places", 1, "occupes", 2)).when(repository).occupationPoste(3, null);

        assertEquals("Le poste « Comptable » compterait 2 titulaires pour 1 place.",
                assertThrows(IllegalArgumentException.class, () -> repository.verifierSansSurnombre(3)).getMessage());
    }
}
