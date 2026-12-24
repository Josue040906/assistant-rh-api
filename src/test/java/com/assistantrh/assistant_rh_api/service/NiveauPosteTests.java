package com.assistantrh.assistant_rh_api.service;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NiveauPosteTests {

    @Test
    void unAgentMonteDUnNiveauAuPlus() {
        assertEquals(Optional.empty(), NiveauPoste.empechementMontee(0, 1, "Chef de division"));
        assertEquals(Optional.empty(), NiveauPoste.empechementMontee(2, 2, "Chef de service"));
        assertEquals(Optional.of("Le poste « Directeur » est un poste de directeur. Un agent ne monte que d'un niveau"
                        + " à la fois : au plus chef de division."),
                NiveauPoste.empechementMontee(0, 3, "Directeur"));
        assertEquals(Optional.of("Le poste « Directeur Général » est un poste de Directeur Général. Un chef de service"
                        + " ne monte que d'un niveau à la fois : au plus directeur."),
                NiveauPoste.empechementMontee(2, 4, "Directeur Général"));
    }

    @Test
    void uneDescenteEstSignaleeSansEtreEmpechee() {
        assertEquals(Optional.empty(), NiveauPoste.avertissementDescente("Lova RAKOTO", 2, 3, "Directeur"));
        assertEquals(Optional.of("Lova RAKOTO, chef de service, passerait au niveau agent sur le poste"
                        + " « Assistant RH » : une descente de 2 niveaux."),
                NiveauPoste.avertissementDescente("Lova RAKOTO", 2, 0, "Assistant RH"));
        assertEquals(Optional.of("Tojo, directeur, passerait au niveau chef de service sur le poste"
                        + " « Chef de service » : une descente de 1 niveau."),
                NiveauPoste.avertissementDescente("Tojo", 3, 2, "Chef de service"));
    }

    @Test
    void uneDescenteDecideeSeDitAuPresentAvecSaDate() {
        assertEquals(Optional.of("Lova RAKOTO, chef de service, passe au niveau agent sur le poste"
                        + " « Assistant RH » à compter du 15/01/2027 : une descente de 2 niveaux."),
                NiveauPoste.annonceDescente("Lova RAKOTO", 2, 0, "Assistant RH", java.time.LocalDate.of(2027, 1, 15)));
        assertEquals(Optional.empty(),
                NiveauPoste.annonceDescente("Lova RAKOTO", 2, 2, "Chef de service", java.time.LocalDate.of(2027, 1, 15)));
    }
}
