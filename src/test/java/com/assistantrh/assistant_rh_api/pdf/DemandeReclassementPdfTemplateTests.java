package com.assistantrh.assistant_rh_api.pdf;

import com.assistantrh.assistant_rh_api.model.AgentDocumentInfo;
import com.assistantrh.assistant_rh_api.model.Document;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemandeReclassementPdfTemplateTests {

    private final DemandeReclassementPdfTemplate template = new DemandeReclassementPdfTemplate();

    private final AgentDocumentInfo agent = new AgentDocumentInfo(
            "Rakoto", "Jean", "AG-042", "Service RH", "Direction RH", "Gestionnaire",
            "III", "Corps administratif", "1re classe", 1, LocalDate.of(2010, 1, 1));

    private Document document(Map<String, Object> donnees) {
        return new Document(16, "DOC-2026-00016", 9, 42, "Chef du Service du Personnel",
                "Demande de reclassement", LocalDate.of(2026, 12, 21), null, "CREE",
                null, null, null, donnees);
    }

    @Test
    void ecritLeDiplomeEtLesDeuxSituations() throws Exception {
        PdfDocumentContent contenu = template.creer(document(Map.of(
                "diplome", Map.of("intitule", "Master en gestion", "niveau", "Bac+5", "dateObtention", "2024-07-15"),
                "situationActuelle", Map.of("categorieCode", "III", "corpsLibelle", "Corps administratif",
                        "gradeCode", "2C1E", "indice", 540),
                "situationDemandee", Map.of("categorieCode", "V", "corpsLibelle", "Corps des attachés",
                        "gradeCode", "A2C1E", "indice", 560),
                "dateEffetSouhaitee", "2027-01-01",
                "motif", "Diplôme obtenu en cours de carrière")), agent);

        assertEquals("Diplôme", contenu.champs().get(0).label());
        assertEquals("Master en gestion (Bac+5), obtenu le 15/07/2024", contenu.champs().get(0).value());
        assertEquals("Catégorie III · Corps administratif · 2C1E (indice 540)", contenu.champs().get(1).value());
        assertEquals("Catégorie V · Corps des attachés · A2C1E (indice 560)", contenu.champs().get(2).value());
        assertEquals("01/01/2027", contenu.champs().get(3).value());

        byte[] pdf = new PdfDocumentGenerator().generer(contenu);
        PdfReader reader = new PdfReader(pdf);
        try {
            String texte = new PdfTextExtractor(reader).getTextFromPage(1);
            assertTrue(texte.contains("DEMANDE DE RECLASSEMENT"));
            assertTrue(texte.contains("Jean Rakoto"));
            assertTrue(texte.contains("Master en gestion"));
            assertTrue(texte.contains("Diplôme obtenu en cours de carrière"));
        } finally {
            reader.close();
        }
    }

    @Test
    void refuseUneDemandeSansSituationDemandee() {
        assertThrows(IllegalArgumentException.class,
                () -> template.creer(document(Map.of("situationActuelle", Map.of())), agent));
    }
}
