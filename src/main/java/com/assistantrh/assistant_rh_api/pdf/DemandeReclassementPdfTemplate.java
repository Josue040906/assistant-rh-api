package com.assistantrh.assistant_rh_api.pdf;

import com.assistantrh.assistant_rh_api.model.AgentDocumentInfo;
import com.assistantrh.assistant_rh_api.model.Document;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** La lettre de demande de reclassement : le diplôme, la situation actuelle et celle demandée. */
@Component
public class DemandeReclassementPdfTemplate {

    public PdfDocumentContent creer(Document document, AgentDocumentInfo agent) {
        Objects.requireNonNull(document, "Le document est obligatoire.");
        Objects.requireNonNull(agent, "Les informations de l'agent sont obligatoires.");

        List<PdfDocumentField> champs = new ArrayList<>();
        Object diplome = document.donnees().get("diplome");
        if (diplome instanceof Map<?, ?> titre && titre.get("intitule") != null) {
            String obtenu = titre.get("dateObtention") == null ? "" : ", obtenu le " + jour(titre.get("dateObtention").toString());
            String niveau = titre.get("niveau") == null ? "" : " (" + titre.get("niveau") + ")";
            champs.add(new PdfDocumentField("Diplôme", titre.get("intitule") + niveau + obtenu));
        }
        champs.addAll(SuiteDeDemande.champ(document.donnees()));
        champs.add(new PdfDocumentField(SuiteDeDemande.libelleDepart(document.donnees()),
                situation(document.donnees().get("situationActuelle"), "situationActuelle")));
        champs.add(new PdfDocumentField("Situation demandée",
                situation(document.donnees().get("situationDemandee"), "situationDemandee")));
        Object effet = document.donnees().get("dateEffetSouhaitee");
        if (effet != null) {
            champs.add(new PdfDocumentField("Date d'effet souhaitée", jour(effet.toString())));
        }

        String texte = "J'ai l'honneur de solliciter mon reclassement dans la catégorie correspondant "
                + "à mon diplôme le plus élevé, au grade dont l'indice est égal ou immédiatement "
                + "supérieur à " + SuiteDeDemande.indiceDeDepart(document.donnees()) + ".";
        Object motif = document.donnees().get("motif");
        if (motif instanceof String justification && !justification.isBlank()) {
            texte += "\n\nMotif : " + justification;
        }

        return new PdfDocumentContent(
                "MINISTERE DE L'ECONOMIE ET DES FINANCES",
                "Fitiavana tanindrazana fandrosoana",
                "DEMANDE DE RECLASSEMENT",
                document.referenceDocument(),
                agent.nomComplet(),
                agent.matricule(),
                agent.serviceEtDivision(),
                agent.poste(),
                document.destinataire(),
                "Demande de reclassement",
                texte,
                champs,
                Objects.requireNonNull(document.dateDocument(), "La date du document est obligatoire pour le PDF.")
        );
    }

    /** « Catégorie V · Corps des … · B2-1 (indice 1200) ». */
    private String situation(Object valeur, String champ) {
        if (!(valeur instanceof Map<?, ?> situation)) {
            throw new IllegalArgumentException("La donnée '" + champ + "' est absente ou invalide.");
        }
        String categorie = situation.get("categorieCode") == null ? null : "Catégorie " + situation.get("categorieCode");
        String corps = situation.get("corpsLibelle") == null ? null : situation.get("corpsLibelle").toString();
        String grade = situation.get("gradeCode") == null ? null
                : situation.get("gradeCode") + (situation.get("indice") == null ? "" : " (indice " + situation.get("indice") + ")");
        String texte = Stream.of(categorie, corps, grade).filter(Objects::nonNull).collect(Collectors.joining(" · "));
        return texte.isEmpty() ? "Non renseignée" : texte;
    }

    private static String jour(String date) {
        String[] parties = date.length() >= 10 ? date.substring(0, 10).split("-") : new String[0];
        return parties.length == 3 ? parties[2] + "/" + parties[1] + "/" + parties[0] : date;
    }
}
