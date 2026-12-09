package com.assistantrh.assistant_rh_api.exception;

import java.util.List;
import java.util.Map;

/**
 * Plusieurs postes portent l'intitulé donné (par exemple « Chef de service ») :
 * l'API ne choisit pas et renvoie les candidats, avec leur service, pour préciser.
 */
public class PosteAmbiguException extends RuntimeException {
    private final List<Map<String, Object>> candidats;

    public PosteAmbiguException(String designation, List<Map<String, Object>> candidats) {
        super("Plusieurs postes correspondent à « " + designation + " ». Précisez le service.");
        this.candidats = List.copyOf(candidats);
    }

    public List<Map<String, Object>> getCandidats() {
        return candidats;
    }
}
