package com.assistantrh.assistant_rh_api.service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

/**
 * Les niveaux de poste de l'organigramme, du plus bas au plus haut (fonction SQL
 * niveau_poste). Un agent monte d'un niveau au plus ; il peut descendre, mais on
 * le signale.
 */
public final class NiveauPoste {

    public static final List<String> LIBELLES =
            List.of("agent", "chef de division", "chef de service", "directeur", "Directeur Général");

    private NiveauPoste() {
    }

    public static String libelle(int niveau) {
        return LIBELLES.get(Math.max(0, Math.min(niveau, LIBELLES.size() - 1)));
    }

    /** « d'agent », « de chef de service »… */
    public static String deLibelle(int niveau) {
        String libelle = libelle(niveau);
        return ("aeiouAEIOU".indexOf(libelle.charAt(0)) >= 0 ? "d'" : "de ") + libelle;
    }

    /** Le refus d'une montée de plus d'un niveau ; vide sinon. */
    public static Optional<String> empechementMontee(int actuel, int vise, String intitule) {
        if (vise <= actuel + 1) {
            return Optional.empty();
        }
        return Optional.of("Le poste « " + intitule + " » est un poste " + deLibelle(vise) + ". Un "
                + libelle(actuel) + " ne monte que d'un niveau à la fois : au plus " + libelle(actuel + 1) + ".");
    }

    /** L'avertissement d'une descente de niveau pas encore décidée ; vide si l'agent ne descend pas. */
    public static Optional<String> avertissementDescente(String agent, int actuel, int vise, String intitule) {
        return descente(agent, actuel, vise, intitule, "passerait", "");
    }

    /** La même descente, décidée : « … passe au niveau agent … à compter du 24/12/2026 : … ». */
    public static Optional<String> annonceDescente(String agent, int actuel, int vise, String intitule, LocalDate effet) {
        return descente(agent, actuel, vise, intitule, "passe",
                effet == null ? "" : " à compter du " + effet.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
    }

    private static Optional<String> descente(String agent, int actuel, int vise, String intitule, String verbe,
                                             String quand) {
        if (vise >= actuel) {
            return Optional.empty();
        }
        int ecart = actuel - vise;
        return Optional.of(agent + ", " + libelle(actuel) + ", " + verbe + " au niveau " + libelle(vise)
                + " sur le poste « " + intitule + " »" + quand + " : une descente de " + ecart
                + " niveau" + (ecart > 1 ? "x" : "") + ".");
    }
}
