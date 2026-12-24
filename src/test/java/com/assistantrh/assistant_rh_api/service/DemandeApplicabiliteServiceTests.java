package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.AffectationRepository;
import com.assistantrh.assistant_rh_api.repository.DocumentRhRepository;
import com.assistantrh.assistant_rh_api.repository.RetraiteRepository;
import com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DemandeApplicabiliteServiceTests {
    private final SituationCarriereRepository situations = mock(SituationCarriereRepository.class);
    private final AffectationRepository affectations = mock(AffectationRepository.class);
    private final RetraiteRepository retraites = mock(RetraiteRepository.class);
    private final DocumentRhRepository documents = mock(DocumentRhRepository.class);
    private final AffectationService affectation = mock(AffectationService.class);
    private final CongeService conges = mock(CongeService.class);
    private final TitularisationService titularisation = mock(TitularisationService.class);
    private final com.assistantrh.assistant_rh_api.repository.OperationsEngageesRepository engagees =
            mock(com.assistantrh.assistant_rh_api.repository.OperationsEngageesRepository.class);
    private final DemandeApplicabiliteService service = new DemandeApplicabiliteService(
            situations, affectations, retraites, documents, affectation, conges, titularisation,
            new ConcurrenceOperations(engagees));

    private final LocalDate demain = LocalDate.now().plusDays(1);

    private void situation(int echelonId, LocalDate debut) {
        Map<String, Object> actuelle = new HashMap<>();
        actuelle.put("echelon_id", echelonId);
        actuelle.put("date_debut", debut);
        actuelle.put("grade_code", "2C1E");
        actuelle.put("grade_libelle", "2e classe, 1er échelon");
        when(situations.findSituationActuelle(42)).thenReturn(Optional.of(actuelle));
    }

    @Test
    void uneDemandePourUnAgentPartiDevientImpossible() {
        when(retraites.departHorsRetraite(42)).thenReturn(Optional.of(
                Map.of("date_depart", java.sql.Date.valueOf(LocalDate.of(2026, 11, 26)), "motif", "DISPONIBILITE")));

        assertEquals(Optional.of("L'agent a quitté le service le 26/11/2026 (mise en disponibilité)."),
                service.empechement("CONGE", 42, Map.of("dateDebut", "2026-12-17", "dateFin", "2026-12-21"), null, 9L));
    }

    @Test
    void unAvancementDemandeAvantUnReclassementDevientCaduc() {
        situation(7, LocalDate.now());

        assertEquals(Optional.of("La situation de carrière de l'agent a changé depuis la demande"
                        + " (grade actuel : 2C1E — 2e classe, 1er échelon) : elle ne peut plus être appliquée."),
                service.empechement("AVANCEMENT", 42,
                        Map.of("situationActuelle", Map.of("echelonId", 4)), demain, 9L));
    }

    @Test
    void unAvancementDontLaSituationNAPasChangeResteApplicable() {
        situation(4, LocalDate.now().minusYears(3));

        assertEquals(Optional.empty(), service.empechement("AVANCEMENT", 42,
                Map.of("situationActuelle", Map.of("echelonId", 4)), demain, 9L));
    }

    @Test
    void unAgentPartiALaRetraiteNePeutPlusRienRecevoir() {
        when(retraites.dateRetraite(42)).thenReturn(Optional.of(LocalDate.of(2026, 11, 3)));

        assertEquals(Optional.of("L'agent est parti à la retraite le 03/11/2026."),
                service.empechement("MUTATION", 42, Map.of(), demain, 9L));
    }

    @Test
    void uneMutationVaVersLePosteEtLeServiceDemandes() {
        Map<String, Object> cible = new HashMap<>();
        cible.put("posteId", 7);
        cible.put("serviceId", 2);

        assertEquals(new DemandeApplicabiliteService.CibleMutation(7, 2),
                service.cibleMutation(42, Map.of("situationDemandee", cible)));
    }

    @Test
    void unNouveauServiceSansPosteNeSeResoutPas() {
        when(affectations.findActiveByEmployeId(42)).thenReturn(Map.of("poste_id", 3, "service_id", 2));
        Map<String, Object> cible = new HashMap<>();
        cible.put("serviceId", 8);

        assertEquals("Précisez le service et le poste : une affectation exige un poste.",
                assertThrows(IllegalArgumentException.class,
                        () -> service.cibleMutation(42, Map.of("situationDemandee", cible))).getMessage());
        assertEquals(Optional.of("Précisez le service et le poste : une affectation exige un poste."),
                service.empechement("MUTATION", 42, Map.of("situationDemandee", cible), demain, null));
    }

    @Test
    void uneMutationEstVerifieeParLaMemeRegleQueLaMutationDirecte() {
        when(affectation.empechementMutation(42, 12, 5, demain))
                .thenReturn(Optional.of("L'agent occupe déjà ce poste dans ce service : rien ne changerait."));

        assertEquals(Optional.of("L'agent occupe déjà ce poste dans ce service : rien ne changerait."),
                service.empechement("MUTATION", 42,
                        Map.of("situationDemandee", Map.of("posteId", 12, "serviceId", 5)), demain, null));
        verify(affectation).empechementMutation(42, 12, 5, demain);
    }

    @Test
    void unCongeSansSoldeSuffisantEstEmpeche() {
        LocalDate debut = LocalDate.of(2026, 12, 1);
        when(conges.analyser(42, debut)).thenReturn(Map.of("solde", new BigDecimal("2.5")));

        assertEquals(Optional.of("Solde insuffisant : 2.5 jours disponibles au 01/12/2026, 5 demandés."),
                service.empechement("CONGE", 42,
                        Map.of("dateDebut", "2026-12-01", "dateFin", "2026-12-05"), debut, 9L));
    }

    @Test
    void unCongeQuiChevaucheUnAutreEstEmpecheSansSeCompterLuiMeme() {
        LocalDate debut = LocalDate.of(2026, 12, 1);
        when(documents.congeEnConflit(42, debut, LocalDate.of(2026, 12, 5), 9L))
                .thenReturn(Optional.of("du 02/12/2026 au 03/12/2026"));

        assertEquals(Optional.of("L'agent a déjà un congé du 02/12/2026 au 03/12/2026 sur ces dates."),
                service.empechement("CONGE", 42,
                        Map.of("dateDebut", "2026-12-01", "dateFin", "2026-12-05"), debut, 9L));
    }

    @Test
    void uneDeuxiemeDemandeDeLaMemeOperationEstEnDouble() {
        when(engagees.deLAgent(42)).thenReturn(java.util.List.of(Map.of("nature", "DEMANDE", "id", 9L,
                "operation", "AVANCEMENT", "reference", "DOC-2026-00009", "statut", "CREE")));

        assertEquals(Optional.of("La demande DOC-2026-00009 est déjà en cours pour cette opération : traitez-la ou annulez-la."),
                service.empechement("AVANCEMENT", 42, Map.of("situationActuelle", Map.of("echelonId", 4)), demain, null));
    }

    @Test
    void unCongeSurLesMemesJoursQuUneDemandeEnCoursEstEnDouble() {
        LocalDate debut = LocalDate.of(2026, 10, 26);
        LocalDate fin = LocalDate.of(2026, 11, 3);
        when(documents.demandeOuverteEnDouble(42, "CONGE", 21L, debut, fin)).thenReturn(Optional.of("DOC-2026-00002"));

        assertEquals(Optional.of("La demande de congé DOC-2026-00002, encore en cours, couvre déjà une partie de ces jours."),
                service.empechement("CONGE", 42, Map.of("dateDebut", "2026-10-26", "dateFin", "2026-11-03"), debut, 21L));
    }

    @Test
    void unCongeACachevalSurDeuxAnneesEstEmpecheDesLaDemande() {
        String attendu = "Un congé ne peut pas chevaucher deux années : les droits repartent à zéro"
                + " au 1er janvier. Faites deux demandes, une par année.";
        Map<String, Object> dates = Map.of("dateDebut", "2027-12-30", "dateFin", "2028-01-02");

        assertEquals(Optional.of(attendu), service.empechement("CONGE", 42, dates, LocalDate.of(2027, 12, 30), null));
        assertEquals(Optional.of(attendu), service.empechement("CONGE", 42, dates, LocalDate.of(2027, 12, 30), 9L));
    }

    @Test
    void uneNouvelleDemandeDeCongeNeCommencePasDansLePasse() {
        LocalDate avantHier = LocalDate.now().minusDays(2);

        assertEquals(Optional.of("Le congé ne peut pas commencer dans le passé ("
                        + avantHier.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                        + ") : choisissez aujourd'hui ou une date à venir."),
                service.empechement("CONGE", 42,
                        Map.of("dateDebut", avantHier.toString(), "dateFin", avantHier.toString()), avantHier, null));
    }

    @Test
    void uneNouvelleDemandeDeRetraiteTropTotEstRefuseeAvecLaDatePossible() {
        when(documents.dateRetraitePossible(42)).thenReturn(Optional.of(LocalDate.of(2042, 12, 12)));

        assertEquals(Optional.of("La durée de service exigée sera atteinte le 12/12/2042 : le départ ne peut pas la précéder."),
                service.empechement("RETRAITE", 42, Map.of(), LocalDate.of(2027, 1, 31), null));
    }

    @Test
    void uneRetraiteNePeutPasPrecederLaDureeDeServiceExigee() {
        when(documents.dateRetraitePossible(42)).thenReturn(Optional.of(LocalDate.of(2027, 3, 1)));

        assertEquals(Optional.of("La durée de service exigée sera atteinte le 01/03/2027 : le départ ne peut pas la précéder."),
                service.empechement("RETRAITE", 42, Map.of(), LocalDate.of(2027, 1, 1), 9L));
    }

    @Test
    void uneTitularisationDUnAgentDejaFonctionnaireEstEmpechee() {
        situation(4, LocalDate.now().minusYears(1));
        when(titularisation.analyser(42, demain)).thenReturn(Map.of("possible", false,
                "raison", "L'agent est déjà fonctionnaire."));

        assertEquals(Optional.of("L'agent est déjà fonctionnaire."), service.empechement("TITULARISATION", 42,
                Map.of("situationActuelle", Map.of("echelonId", 4)), demain, 9L));
    }

    private final ReclassementService reclassement = mock(ReclassementService.class);

    private Map<String, Object> demandeReclassement() {
        return Map.of("situationActuelle", Map.of("echelonId", 4, "categorieId", 3),
                "situationDemandee", Map.of("categorieId", 5));
    }

    private void proposition(boolean eligible, int categorieActuelle, int categorieProposee) {
        service.setReclassementService(reclassement);
        when(reclassement.analyser(42)).thenReturn(Map.of("eligible", eligible,
                "situationActuelle", Map.of("categorieId", categorieActuelle),
                "situationProposee", Map.of("categorieId", categorieProposee, "categorieCode", "VI")));
    }

    @Test
    void unReclassementToujoursNecessaireResteApplicable() {
        situation(4, LocalDate.now().minusYears(1));
        proposition(true, 3, 5);

        assertEquals(Optional.empty(), service.empechement("RECLASSEMENT", 42, demandeReclassement(), demain, 9L));
    }

    @Test
    void unReclassementDevenuInutileEstSignale() {
        situation(4, LocalDate.now().minusYears(1));
        proposition(false, 5, 5);

        assertEquals(Optional.of("Aucun reclassement n'est plus nécessaire : la situation de l'agent correspond déjà à ses diplômes."),
                service.empechement("RECLASSEMENT", 42, demandeReclassement(), demain, 9L));
    }

    @Test
    void unNouveauDiplomeQuiMeneAUneAutreCategorieRendLaDemandeCaduque() {
        situation(4, LocalDate.now().minusYears(1));
        proposition(true, 3, 6);

        assertEquals(Optional.of("Les diplômes de l'agent mènent désormais à une autre catégorie (VI) :"
                        + " annulez cette demande et préparez-en une nouvelle."),
                service.empechement("RECLASSEMENT", 42, demandeReclassement(), demain, 9L));
    }

    @Test
    void unAvancementSurvenuDepuisLaDemandeDeReclassementLaRendCaduque() {
        situation(5, LocalDate.now());
        proposition(true, 3, 5);

        assertEquals(true, service.empechement("RECLASSEMENT", 42, demandeReclassement(), demain, 9L)
                .orElseThrow().startsWith("La situation de carrière de l'agent a changé depuis la demande"));
    }

    private Map<String, Object> base(String statut) {
        Map<String, Object> base = new HashMap<>();
        base.put("id", 12L);
        base.put("statut", statut);
        base.put("reference_document", "DOC-12");
        return base;
    }

    @Test
    void uneDemandeALaSuiteDUneDemandeRefuseeOuAnnuleeNePeutPlusSAppliquer() {
        Map<String, Object> donnees = Map.of("suiteDe", Map.of("documentId", 12),
                "situationActuelle", Map.of("echelonId", 9));
        when(documents.trouverPourCycle(12L)).thenReturn(Optional.of(base("REFUSE")));
        assertEquals(Optional.of("Cette demande est la suite de la demande DOC-12, qui a été refusée : la situation"
                        + " dont elle part n'existera pas. Annulez-la et préparez-en une nouvelle."),
                service.empechement("AVANCEMENT", 42, donnees, demain.plusYears(3), 30L));

        when(documents.trouverPourCycle(12L)).thenReturn(Optional.of(base("ANNULE")));
        assertTrue(service.empechement("AVANCEMENT", 42, donnees, demain.plusYears(3), 30L)
                .orElseThrow().contains("qui a été annulée"));
    }

    @Test
    void uneDemandeALaSuiteSeVerifieDepuisLaSituationQueDonneraLaPrecedente() {
        situation(4, LocalDate.now().minusYears(3));
        when(documents.trouverPourCycle(12L)).thenReturn(Optional.of(base("ACCEPTE")));
        PointsDeDepart points = mock(PointsDeDepart.class);
        service.setPointsDeDepart(points);
        Map<String, Object> projetee = new HashMap<>();
        projetee.put("echelon_id", 9);
        projetee.put("date_debut", demain);
        when(points.apres(42, 12L)).thenReturn(new PointDeDepart(projetee, Map.of(), Map.of("documentId", 12L)));
        Map<String, Object> ligneBase = new HashMap<>(Map.of("nature", "DEMANDE", "id", 12L, "operation",
                "TITULARISATION", "reference", "DOC-12", "statut", "ACCEPTE"));
        ligneBase.put("date_effet", java.sql.Date.valueOf(demain));
        Map<String, Object> ligneSuite = new HashMap<>(Map.of("nature", "DEMANDE", "id", 30L, "operation",
                "AVANCEMENT", "reference", "DOC-30", "statut", "CREE", "suite_de", 12L));
        ligneSuite.put("date_effet", java.sql.Date.valueOf(demain.plusYears(3)));
        when(engagees.deLAgent(42)).thenReturn(List.of(ligneBase, ligneSuite));

        // Elle part de l'échelon 9, que donnera la titularisation : ni gelée par elle, ni caduque.
        assertEquals(Optional.empty(), service.empechement("AVANCEMENT", 42,
                Map.of("suiteDe", Map.of("documentId", 12), "situationActuelle", Map.of("echelonId", 9)),
                demain.plusYears(3), 30L));
        // Sans le lien, la même demande serait gelée par la titularisation en cours.
        assertTrue(service.empechement("AVANCEMENT", 42, Map.of("situationActuelle", Map.of("echelonId", 9)),
                demain.plusYears(3), 30L).orElseThrow().contains("DOC-12"));
    }
}
