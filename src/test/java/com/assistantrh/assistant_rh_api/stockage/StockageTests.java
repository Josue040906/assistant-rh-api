package com.assistantrh.assistant_rh_api.stockage;

import com.assistantrh.assistant_rh_api.pdf.PhotoAgentStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StockageTests {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};

    @TempDir
    Path racine;

    @Test
    void leStockageLocalNAccepteQueDesClesSuresEtNEcrasePasUnFichier() {
        StockageLocal stockage = new StockageLocal(racine);
        stockage.ecrire("employes/agent-1-a.png", PNG, "image/png");

        assertArrayEquals(PNG, stockage.lire("employes/agent-1-a.png").orElseThrow());
        assertThrows(IllegalStateException.class, () -> stockage.ecrire("employes/agent-1-a.png", PNG, "image/png"));
        assertThrows(IllegalArgumentException.class, () -> stockage.lire("employes/../secret.txt"));
        assertThrows(IllegalArgumentException.class, () -> stockage.lire("autre/fichier.png"));
        assertThrows(IllegalArgumentException.class, () -> stockage.lire("employes/sous/dossier.png"));
        stockage.supprimer("employes/agent-1-a.png");
        assertTrue(stockage.lire("employes/agent-1-a.png").isEmpty());
    }

    @Test
    void unePhotoDoitEtreUneImageEtGardeSonLienHabituel() {
        PhotoAgentStorage photos = new PhotoAgentStorage(new StockageLocal(racine));

        String lien = photos.enregistrer(7, PNG);

        assertTrue(lien.matches("/uploads/employes/agent-7-[0-9a-f-]{36}\\.png"), lien);
        assertArrayEquals(PNG, photos.lire(lien.substring("/uploads/employes/".length())).orElseThrow());
        assertThrows(IllegalArgumentException.class,
                () -> photos.enregistrer(7, "%PDF-1.7".getBytes(StandardCharsets.US_ASCII)));
        assertThrows(IllegalArgumentException.class,
                () -> photos.enregistrer(7, "<html>".getBytes(StandardCharsets.US_ASCII)));
        assertThrows(IllegalArgumentException.class, () -> photos.lire("../../secret.png"));
        assertTrue(photos.lire("agent-7-essai.png").isEmpty());
    }
}
