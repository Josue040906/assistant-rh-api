package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.ResponsableRepository;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VoieHierarchiqueTests {

    private final ResponsableRepository responsables = mock(ResponsableRepository.class);
    private final VoieHierarchique voie = new VoieHierarchique(responsables);

    private static Map<String, Object> directeur(Integer employeId) {
        Map<String, Object> dg = new HashMap<>();
        dg.put("poste_id", 84);
        dg.put("employe_id", employeId);
        dg.put("prenom", employeId == null ? null : "Tojo");
        dg.put("nom", employeId == null ? null : "RANDRIANARISOA");
        return dg;
    }

    @Test
    void noteLeChefLePlusProcheEtLeDirecteurGeneral() {
        when(responsables.chefsDe(5)).thenReturn(List.of(
                Map.of("fonction", "Chef de la Division des Carrières"),
                Map.of("fonction", "Chef du Service du Personnel")));
        when(responsables.directeurGeneral()).thenReturn(Optional.of(directeur(400)));

        Map<String, Object> resultat = voie.pour(5, "Chef du Service du Personnel");

        assertEquals("Chef de la Division des Carrières", resultat.get("sousCouvertDe"));
        assertEquals("Tojo RANDRIANARISOA", resultat.get("directeurGeneral"));
    }

    @Test
    void pasDeSousCouvertQuandLeChefEstDejaLeDestinataire() {
        when(responsables.chefsDe(4)).thenReturn(List.of(Map.of("fonction", "Chef du Service du Personnel")));
        when(responsables.directeurGeneral()).thenReturn(Optional.of(directeur(null)));

        Map<String, Object> resultat = voie.pour(4, " chef du service du personnel ");

        assertFalse(resultat.containsKey("sousCouvertDe"));
        // Poste libre : la case du Directeur Général reste, sans nom.
        assertEquals("", resultat.get("directeurGeneral"));
    }

    @Test
    void leDirecteurGeneralNeSigneNiNePasseParUnChefPourLuiMeme() {
        when(responsables.chefsDe(400)).thenReturn(List.of());
        when(responsables.directeurGeneral()).thenReturn(Optional.of(directeur(400)));

        assertEquals(Map.of(), voie.pour(400, "Chef du Service du Personnel"));
    }
}
