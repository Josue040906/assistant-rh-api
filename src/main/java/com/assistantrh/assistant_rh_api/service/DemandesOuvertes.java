package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.DocumentRhRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Une demande ouverte (sans réponse ou acceptée) gèle les décisions directes qui
 * la contrediraient :
 * - la même opération se fait par cette demande : on saisit sa réponse signée
 *   puis on l'applique, jamais une décision en double ;
 * - avancement, reclassement et titularisation changent tous le grade : une
 *   demande ouverte pour l'un gèle les deux autres ;
 * - une demande de retraite gèle toute autre opération directe ;
 * - une mutation (échange compris) ne touche pas au grade : elle ne gèle que les
 *   mutations, et un congé ne gèle rien.
 */
@Service
public class DemandesOuvertes {

    private static final List<String> GRADE = List.of("AVANCEMENT", "RECLASSEMENT", "TITULARISATION");

    private static final Map<String, String> NOMS = Map.of(
            "AVANCEMENT", "d'avancement",
            "RECLASSEMENT", "de reclassement",
            "TITULARISATION", "de titularisation",
            "RETRAITE", "de retraite",
            "MUTATION", "de mutation");

    private final DocumentRhRepository documentRhRepository;

    public DemandesOuvertes(DocumentRhRepository documentRhRepository) {
        this.documentRhRepository = documentRhRepository;
    }

    /** Les demandes d'un autre type qui gèlent la décision directe typeCode. */
    public static List<String> gelentAussi(String typeCode) {
        if (GRADE.contains(typeCode)) {
            List<String> codes = new ArrayList<>(GRADE);
            codes.remove(typeCode);
            codes.add("RETRAITE");
            return List.copyOf(codes);
        }
        return "RETRAITE".equals(typeCode) ? List.of() : List.of("RETRAITE");
    }

    public void verifierAucune(Integer employeId, String typeCode) {
        documentRhRepository.demandeOuverte(employeId, typeCode).ifPresent(demande -> {
            boolean acceptee = "ACCEPTE".equals(demande.get("statut"));
            throw new IllegalArgumentException("La demande " + demande.get("reference_document")
                    + (acceptee ? " est acceptée pour cette opération : appliquez-la."
                                : " attend sa réponse pour cette opération : saisissez la réponse signée, puis appliquez-la.")
                    + " Si elle ne vaut plus, annulez-la d'abord.");
        });
        for (String autre : gelentAussi(typeCode)) {
            documentRhRepository.demandeOuverte(employeId, autre).ifPresent(demande -> {
                throw new IllegalArgumentException("La demande " + NOMS.get(autre) + " "
                        + demande.get("reference_document") + " est en cours pour cet agent : "
                        + ("RETRAITE".equals(autre)
                                ? "elle met fin à sa carrière et gèle toute autre opération."
                                : "elle change aussi son grade et gèle cette opération.")
                        + " Traitez-la ou annulez-la d'abord.");
            });
        }
    }
}
