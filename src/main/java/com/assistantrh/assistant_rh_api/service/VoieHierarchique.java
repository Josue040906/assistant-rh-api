package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.ResponsableRepository;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * La voie hiérarchique d'une demande, notée à sa création :
 * - « sousCouvertDe » : la fonction du supérieur de l'agent (le chef le plus proche),
 *   sauf s'il n'en a pas ou si ce chef est déjà le destinataire ;
 * - « directeurGeneral » : le nom du Directeur Général, qui signe la lettre
 *   (vide si le poste est libre), sauf si l'agent est lui-même le Directeur Général.
 * Notées dans la demande, elles ne changent plus si un chef change ensuite.
 */
@Component
public class VoieHierarchique {

    private final ResponsableRepository responsables;

    public VoieHierarchique(ResponsableRepository responsables) {
        this.responsables = responsables;
    }

    public Map<String, Object> pour(Integer employeId, String destinataire) {
        Map<String, Object> voie = new LinkedHashMap<>();
        List<Map<String, Object>> chefs = responsables.chefsDe(employeId);
        if (!chefs.isEmpty()) {
            Object fonction = chefs.get(0).get("fonction");
            if (fonction != null && !memeTexte(fonction.toString(), destinataire)) {
                voie.put("sousCouvertDe", fonction.toString());
            }
        }
        responsables.directeurGeneral().filter(dg -> dg.get("poste_id") != null).ifPresent(dg -> {
            Object titulaire = dg.get("employe_id");
            if (titulaire == null || !Objects.equals(((Number) titulaire).intValue(), employeId)) {
                voie.put("directeurGeneral", nom(dg));
            }
        });
        return voie;
    }

    private static boolean memeTexte(String a, String b) {
        return b != null && a.trim().equalsIgnoreCase(b.trim());
    }

    /** Prénom et nom du titulaire, ou rien si le poste est libre. */
    private static String nom(Map<String, Object> dg) {
        return String.join(" ",
                Objects.toString(dg.get("prenom"), ""),
                Objects.toString(dg.get("nom"), "")).trim();
    }
}
