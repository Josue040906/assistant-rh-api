package com.assistantrh.assistant_rh_api.pdf;

import java.util.List;
import java.util.Map;

/**
 * Une demande faite à la suite d'une autre (données « suiteDe ») : sa lettre part de la
 * situation que l'autre donnera, et le dit. Les mêmes libellés pour toutes les lettres.
 */
final class SuiteDeDemande {

    private SuiteDeDemande() {
    }

    static boolean presente(Map<String, Object> donnees) {
        return donnees != null && donnees.get("suiteDe") instanceof Map<?, ?>;
    }

    /** « Situation actuelle », ou celle d'après la demande précédente. */
    static String libelleDepart(Map<String, Object> donnees) {
        return presente(donnees) ? "Situation après la demande précédente" : "Situation actuelle";
    }

    /** L'indice d'où part le nouveau grade : l'actuel, ou celui que donnera la demande précédente. */
    static String indiceDeDepart(Map<String, Object> donnees) {
        return presente(donnees) ? "l'indice que me donnera la demande précédente" : "mon indice actuel";
    }

    /** La ligne « À la suite de » : la demande précédente et sa date d'effet, ou rien. */
    static List<PdfDocumentField> champ(Map<String, Object> donnees) {
        if (!presente(donnees)) {
            return List.of();
        }
        Map<?, ?> suite = (Map<?, ?>) donnees.get("suiteDe");
        Object reference = suite.get("reference");
        Object effet = suite.get("dateEffet");
        return List.of(new PdfDocumentField("À la suite de",
                "la demande " + (reference == null ? "précédente" : reference)
                        + (effet == null ? "" : ", qui prend effet le " + jour(effet.toString()))));
    }

    private static String jour(String date) {
        String[] parties = date.length() >= 10 ? date.substring(0, 10).split("-") : new String[0];
        return parties.length == 3 ? parties[2] + "/" + parties[1] + "/" + parties[0] : date;
    }
}
