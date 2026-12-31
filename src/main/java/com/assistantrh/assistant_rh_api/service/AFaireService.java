package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.AFaireRepository;
import com.assistantrh.assistant_rh_api.repository.DocumentRhRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Le point du jour : ce qui demande une action de l'utilisateur connecté, du
 * plus urgent au moins urgent, puis ce qui arrive (anciennetés des 30 prochains jours, départs
 * à la retraite de l'année, congés à poser, postes qui se libèrent). Chaque élément dit quoi, combien et où agir : le front
 * l'affiche tel quel et Bandy le présente, sans connaître les règles.
 * Un élément à zéro n'est pas renvoyé.
 */
@Service
public class AFaireService {

    /** Le plan de relève (facultatif : absent dans les tests unitaires). */
    private ReleveService releve;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setReleve(ReleveService releve) {
        this.releve = releve;
    }

    /** Les demandes avec ce qui les empêche d'aboutir (facultatif : absent dans les tests unitaires). */
    private DocumentRhService documents;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setDocuments(DocumentRhService documents) {
        this.documents = documents;
    }

    /** Les pièces justificatives (facultatif : absent dans les tests unitaires). */
    private PieceJustificativeService pieces;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setPieces(PieceJustificativeService pieces) {
        this.pieces = pieces;
    }

    /**
     * La recherche d'agents (facultative : absente dans les tests unitaires) : les avancements
     * et les reclassements à faire se comptent avec le filtre même de la liste qu'ils ouvrent.
     */
    private RechercheAgentAvanceeService recherche;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRecherche(RechercheAgentAvanceeService recherche) {
        this.recherche = recherche;
    }

    /** Les listes ouvertes depuis le point du jour ne montrent que les agents en activité, comme ses comptes. */
    private static final String EN_ACTIVITE = "{\"field\":\"situation\",\"operator\":\"EQ\",\"value\":\"EN_ACTIVITE\"}";

    /** Mois à partir duquel le point du jour rappelle les congés à poser avant le 1er janvier. */
    private static final int MOIS_RAPPEL_CONGES = 10;

    private final AFaireRepository aFaireRepository;
    private final UtilisateurRepository utilisateurRepository;
    private final DocumentRhRepository documentRhRepository;
    private final PosteService posteService;

    public AFaireService(
            AFaireRepository aFaireRepository,
            UtilisateurRepository utilisateurRepository,
            DocumentRhRepository documentRhRepository,
            PosteService posteService
    ) {
        this.aFaireRepository = aFaireRepository;
        this.utilisateurRepository = utilisateurRepository;
        this.documentRhRepository = documentRhRepository;
        this.posteService = posteService;
    }

    public AFaire pour(int utilisateurId) {
        List<Element> elements = new ArrayList<>();
        if (utilisateurRepository.estChefActif(utilisateurId)) {
            ajouter(elements, "comptes_en_attente", "Demandes d'inscription en attente",
                    aFaireRepository.comptesEnAttente(), "/administration/demandes-inscription");
        }
        ajouter(elements, "demandes_sans_reponse", "Demandes dont la réponse signée n'est pas saisie",
                aFaireRepository.demandesSansReponse(), "/documents?statut=CREE");
        // Les mêmes définitions que les filtres de la page Documents : une demande devenue
        // impossible (agent parti, poste pris…) n'est pas « à appliquer » mais à annuler.
        if (documents != null) {
            ajouter(elements, "demandes_applicables", "Demandes acceptées à appliquer",
                    documents.getDocumentsAuStatut("APPLICABLE").size(), "/documents?statut=APPLICABLE");
            ajouter(elements, "demandes_impossibles", "Demandes devenues impossibles, à annuler",
                    documents.getDocumentsAuStatut("BLOQUE").size(), "/documents?statut=BLOQUE");
        } else {
            ajouter(elements, "demandes_applicables", "Demandes acceptées à appliquer",
                    aFaireRepository.demandesApplicables(), "/documents?statut=APPLICABLE");
        }
        // Les e-mails aux agents ne sont pas une tâche à part : ils se préparent depuis chaque notification.
        if (releve != null) {
            ajouter(elements, "releve_a_organiser", "Postes à risque sans successeur désigné",
                    releve.postesARisqueSansReleve(), "/postes?horizon=" + ReleveService.HORIZON_RISQUE_ANNEES);
        }
        // Les dossiers incomplets ne sont plus ici : le filtre de la page Agents les montre.
        if (pieces != null) {
            ajouter(elements, "pieces_manquantes", "Opérations dont une pièce justificative obligatoire manque",
                    ((Number) pieces.incompletes(null).get("total")).intValue(), "/pieces-manquantes");
        }
        if (recherche != null) {
            ajouterRecherche(elements, "avancements_a_faire",
                    "Agents dont l'ancienneté d'échelon est atteinte : avancement à faire", "avancement");
            ajouterRecherche(elements, "reclassements_a_faire",
                    "Agents classés au-dessous de leur diplôme : reclassement à faire", "reclassement");
        }

        // Ce qui arrive : chaque élément ouvre la liste des agents concernés.
        // Après aujourd'hui seulement : une ancienneté déjà atteinte est un avancement à faire (plus haut).
        LocalDate aujourdhui = LocalDate.now();
        LocalDate demain = aujourdhui.plusDays(1);
        LocalDate dansTrenteJours = aujourdhui.plusDays(30);
        ajouter(elements, "anciennetes_30_jours",
                "Agents qui atteignent leur ancienneté d'échelon dans les 30 prochains jours",
                aFaireRepository.ancienneteAtteinteEntre(demain, dansTrenteJours),
                recherche("date_anciennete_echelon", "BETWEEN", demain, dansTrenteJours));
        documentRhRepository.ancienneteRetraiteAnnees().ifPresent(annees -> {
            // Droit à la retraite dans les douze mois = embauché il y a « annees » ans, à douze mois près.
            LocalDate du = aujourdhui.minusYears(annees);
            LocalDate au = aujourdhui.plusMonths(12).minusYears(annees);
            ajouter(elements, "retraites_de_l_annee", "Départs à la retraite possibles dans les 12 prochains mois",
                    aFaireRepository.embauchesEntre(du, au), recherche("date_embauche", "BETWEEN", du, au));
        });
        if (aujourdhui.getMonthValue() >= MOIS_RAPPEL_CONGES) {
            ajouter(elements, "conges_a_poser", "Agents qui ont encore des congés à poser avant le 31/12",
                    aFaireRepository.agentsAvecSoldeConge(),
                    "/agents?recherche=" + encoder("{\"must\":[" + EN_ACTIVITE
                            + ",{\"field\":\"solde_conge\",\"operator\":\"GT\",\"value\":0}]}"));
        }
        ajouter(elements, "postes_se_liberent", "Postes qui se libèrent dans l'année",
                (int) posteService.etatDesPostes(null, null).stream()
                        .filter(poste -> "SE_LIBERE".equals(poste.get("statut"))).count(),
                "/postes?horizon=1");
        return new AFaire(elements);
    }

    /** La page Agents filtrée sur une recherche (un critère de date, entre deux jours). */
    private static String recherche(String champ, String operateur, LocalDate du, LocalDate au) {
        return "/agents?recherche=" + encoder("{\"must\":[" + EN_ACTIVITE + ",{\"field\":\"" + champ
                + "\",\"operator\":\"" + operateur + "\",\"value\":\"" + du + "\",\"upperValue\":\"" + au + "\"}]}");
    }

    /** Une opération à faire : le nombre d'agents dont le champ vaut A_FAIRE, et leur liste. */
    private void ajouterRecherche(List<Element> elements, String code, String libelle, String champ) {
        String criteres = "{\"must\":[" + EN_ACTIVITE + ",{\"field\":\"" + champ
                + "\",\"operator\":\"EQ\",\"value\":\"A_FAIRE\"}]}";
        ajouter(elements, code, libelle, recherche.rechercher(criteres, "COUNT").total(),
                "/agents?recherche=" + encoder(criteres));
    }

    private static String encoder(String texte) {
        return URLEncoder.encode(texte, StandardCharsets.UTF_8);
    }

    private static void ajouter(
            List<Element> elements, String code, String libelle, int nombre, String route
    ) {
        if (nombre > 0) {
            elements.add(new Element(code, libelle, nombre, route));
        }
    }

    public record AFaire(List<Element> elements) {
    }

    public record Element(String code, String libelle, int nombre, String route) {
    }
}
