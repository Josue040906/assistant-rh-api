package com.assistantrh.assistant_rh_api.repository;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

/** La place sur un poste à la date d'effet : un titulaire dont le départ est annoncé avant la libère. */
class PlaceALaDateTests {

    private static final DateTimeFormatter JOUR = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private final AffectationRepository repository = spy(new AffectationRepository(mock(JdbcTemplate.class)));
    private final LocalDate depart = LocalDate.now().plusMonths(2);

    private void poste(int places, int arrivees, LocalDate... departs) {
        doReturn(Map.of("intitule", "Comptable", "places", places, "occupes", departs.length))
                .when(repository).occupationPoste(7, 42);
        doReturn(Arrays.asList(departs)).when(repository).departsAnnonces(7, 42);
        doReturn(arrivees).when(repository).arriveesDecidees(7, 42);
    }

    @Test
    void leSuccesseurArriveLeJourDuDepartDuTitulaire() {
        poste(1, 0, depart);

        assertDoesNotThrow(() -> repository.verifierPlaceLibreAu(7, 42, depart));
    }

    @Test
    void avantLeDepartLePosteEstComplet() {
        poste(1, 0, depart);

        assertEquals("Le poste « Comptable » sera complet le " + depart.minusDays(1).format(JOUR)
                        + " (1/1) : un titulaire part le " + depart.format(JOUR)
                        + ", choisissez cette date ou une date suivante.",
                assertThrows(IllegalArgumentException.class,
                        () -> repository.verifierPlaceLibreAu(7, 42, depart.minusDays(1))).getMessage());
    }

    @Test
    void unTitulaireSansDepartAnnonceGardeSaPlace() {
        poste(1, 0, (LocalDate) null);

        assertThrows(IllegalArgumentException.class,
                () -> repository.verifierPlaceLibreAu(7, 42, depart.plusYears(1)));
    }

    @Test
    void uneArriveeDejaDecideePrendLaPlaceLiberee() {
        poste(1, 1, depart);

        assertEquals("Le poste « Comptable » sera complet le " + depart.format(JOUR)
                        + " (1/1), arrivées déjà décidées comprises : libérez une place ou augmentez son nombre de places.",
                assertThrows(IllegalArgumentException.class,
                        () -> repository.verifierPlaceLibreAu(7, 42, depart)).getMessage());
    }

    @Test
    void aujourdhuiSeuleLOccupationReelleCompte() {
        poste(1, 0, LocalDate.now());

        assertThrows(IllegalArgumentException.class,
                () -> repository.verifierPlaceLibreAu(7, 42, LocalDate.now()));
    }
}
