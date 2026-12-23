package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.exception.ProfilAgentAmbiguException;
import com.assistantrh.assistant_rh_api.dto.ProfilAgentPersonnelDto;
import com.assistantrh.assistant_rh_api.repository.DiplomeRepository;
import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository;
import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Date;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class ProfilAgentService {

    private final EmployeRepository employeRepository;
    private final SituationCarriereRepository situationCarriereRepository;
    private final DiplomeRepository diplomeRepository;
    private final SituationCarriereService situationCarriereService;
    private final UtilisateurRepository utilisateurRepository;

    public ProfilAgentService(
            EmployeRepository employeRepository,
            SituationCarriereRepository situationCarriereRepository,
            DiplomeRepository diplomeRepository,
            SituationCarriereService situationCarriereService,
            UtilisateurRepository utilisateurRepository
    ) {
        this.employeRepository = employeRepository;
        this.situationCarriereRepository = situationCarriereRepository;
        this.diplomeRepository = diplomeRepository;
        this.situationCarriereService = situationCarriereService;
        this.utilisateurRepository = utilisateurRepository;
    }

    /** Le profil complémentaire (facultatif : absent dans les tests unitaires). */
    private ProfilComplementaireService profilComplementaire;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setProfilComplementaire(ProfilComplementaireService profilComplementaire) {
        this.profilComplementaire = profilComplementaire;
    }

    /** Les chefs désignés de l'agent (facultatif : absent dans les tests unitaires). */
    private ResponsableService responsables;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setResponsables(ResponsableService responsables) {
        this.responsables = responsables;
    }

    /**
     * Les chefs de l'agent, du plus proche au plus haut : niveau (DIVISION, SERVICE,
     * DIRECTION), structure dirigée, poste, et titulaire (vide : poste libre).
     */
    private List<Map<String, Object>> chefs(Integer employeId) {
        if (responsables == null || employeId == null) {
            return List.of();
        }
        return responsables.chefsDe(employeId).stream().map(chef -> {
            Map<String, Object> ligne = new LinkedHashMap<>();
            ligne.put("niveau", chef.get("niveau"));
            ligne.put("structure", chef.get("structure"));
            ligne.put("poste", chef.get("poste"));
            ligne.put("titulaire", chef.get("employe_id") == null ? null
                    : (java.util.Objects.toString(chef.get("prenom"), "") + " "
                            + java.util.Objects.toString(chef.get("nom"), "")).strip());
            ligne.put("matricule", chef.get("matricule"));
            return ligne;
        }).toList();
    }

    /**
     * Retourne le profil détaillé d'un agent identifié par matricule ou nom.
     * Les données complémentaires sont chargées à partir de l'identifiant
     * employe_id, puis assemblées sans modifier les clés déjà exposées par l'API.
     */
    public Optional<Map<String, Object>> obtenirProfilAgent(String requete) {
        if (requete == null || requete.isBlank()) {
            return Optional.empty();
        }

        List<Map<String, Object>> correspondances =
                employeRepository.findExactProfileMatches(requete);
        if (correspondances.isEmpty()) {
            return Optional.empty();
        }
        if (correspondances.size() > 1) {
            throw new ProfilAgentAmbiguException(
                    requete.trim(),
                    correspondances.stream().map(ProfilAgentService::candidat).toList()
            );
        }

        Map<String, Object> profil = new LinkedHashMap<>(correspondances.get(0));
        Integer employeId = integerValue(profil.get("id"));
        if (employeId == null || employeId <= 0) {
            return Optional.of(profil);
        }

        // findById contient les informations détaillées déjà utilisées ailleurs.
        Map<String, Object> details = employeRepository.findById(employeId)
                .orElse(Map.of());

        Map<String, Object> informationsPersonnelles = new LinkedHashMap<>();
        informationsPersonnelles.put("sexe", details.get("sexe"));
        informationsPersonnelles.put("adresse", details.get("adresse"));
        informationsPersonnelles.put("telephone", details.get("telephone"));
        informationsPersonnelles.put("emailAgent", details.get("email_agent"));
        informationsPersonnelles.put("dateNaissance", details.get("date_naissance"));
        informationsPersonnelles.put("lieuNaissance", details.get("lieu_naissance"));
        informationsPersonnelles.put("localiteResidenceId", details.get("localite_residence_id"));
        informationsPersonnelles.put("localiteResidenceNom", details.get("localite_residence_nom"));
        informationsPersonnelles.put("localiteResidenceNiveau", details.get("localite_residence_niveau"));
        profil.put("informationsPersonnelles", informationsPersonnelles);

        Map<String, Object> situationProfessionnelle = new LinkedHashMap<>();
        situationProfessionnelle.put("dateEmbauche", details.get("date_embauche"));
        situationProfessionnelle.put("typeEmploi", details.get("type_emploi"));
        situationProfessionnelle.put("categorie", details.get("categorie"));
        situationProfessionnelle.put("corps", details.get("corps"));
        situationProfessionnelle.put("corpsLibelle", details.get("corps_libelle"));
        situationProfessionnelle.put("classe", details.get("classe_libelle"));
        situationProfessionnelle.put("classeOrdre", details.get("classe_ordre"));
        situationProfessionnelle.put("echelon", details.get("echelon_ordre"));
        situationProfessionnelle.put("gradeCode", details.get("grade_code"));
        situationProfessionnelle.put("grade", details.get("grade_libelle"));
        situationProfessionnelle.put("parcours", details.get("parcours_libelle"));
        situationProfessionnelle.put("indice", details.get("indice"));
        situationProfessionnelle.put("dateRetraite", details.get("date_retraite"));
        // Un agent parti (retraite, démission, décès…) reste au dossier : le profil le dit.
        Object motifDepart = details.get("motif_depart");
        situationProfessionnelle.put("enActivite", details.get("date_depart") == null && details.get("date_retraite") == null);
        situationProfessionnelle.put("dateDepart", details.get("date_depart"));
        situationProfessionnelle.put("motifDepart", motifDepart == null ? null
                : DepartService.LIBELLES_MOTIFS.getOrDefault(String.valueOf(motifDepart), String.valueOf(motifDepart)));
        situationProfessionnelle.put("enCongeJusquau", details.get("en_conge_jusquau"));
        situationProfessionnelle.put("dateDebutSituation", details.get("carriere_date_debut"));
        situationProfessionnelle.put("poste", details.get("poste"));
        situationProfessionnelle.put("service", details.get("service"));
        situationProfessionnelle.put("direction", details.get("direction"));
        situationProfessionnelle.put("division", details.get("division"));
        situationProfessionnelle.put("descriptionDivision", details.get("description_division"));
        situationProfessionnelle.put("chefs", chefs(employeId));
        situationProfessionnelle.put("dateDebutAffectation", details.get("affectation_date_debut"));
        // Ce que fait le poste et le service, d'après les descriptions de l'organisation.
        situationProfessionnelle.put("descriptionPoste", details.get("description_poste"));
        situationProfessionnelle.put("descriptionService", details.get("description_service"));
        profil.put("situationProfessionnelle", situationProfessionnelle);

        profil.put(
                "historiqueCarriere",
                situationCarriereRepository.findHistorique(employeId)
                        .stream()
                        .map(this::formatCareerStep)
                        .toList()
        );
        profil.put("diplomes", diplomeRepository.findByEmployeId(employeId));
        Map<String, Object> competencesEtFormations = competencesEtFormations(employeId);
        if (competencesEtFormations != null) {
            profil.put("competencesEtFormations", competencesEtFormations);
        }

        // Cette analyse existante calcule l'ancienneté, la durée requise,
        // l'éligibilité indicative et l'évolution selon les règles du backend.
        situationCarriereService.analyserEvolutionCarriere(employeId)
                .ifPresent(analyse -> profil.put("evolutionCarriere", analyse));

        return Optional.of(profil);
    }

    public ProfilAgentPersonnelDto obtenirMonProfilAgent(Integer utilisateurId) {
        if (utilisateurId == null || utilisateurId <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Identité utilisateur invalide."
            );
        }
        if (!utilisateurRepository.estAgentSpersActif(utilisateurId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Un compte agent SPERS actif est requis."
            );
        }

        Map<String, Object> agent = employeRepository.findByUserId(utilisateurId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Aucun profil agent n’est associé à ce compte."
                ));
        Integer employeId = integerValue(agent.get("id"));
        List<ProfilAgentPersonnelDto.EtapeCarriere> parcours =
                situationCarriereRepository.findHistorique(employeId).stream()
                        .map(this::careerStep)
                        .toList();

        return new ProfilAgentPersonnelDto(
                textValue(agent.get("matricule")),
                textValue(agent.get("nom")),
                textValue(agent.get("prenom")),
                textValue(agent.get("email")),
                dateValue(agent.get("date_embauche")),
                textValue(agent.get("type_emploi")),
                textValue(agent.get("categorie")),
                textValue(agent.get("corps_libelle")),
                textValue(agent.get("poste")),
                textValue(agent.get("service")),
                textValue(agent.get("direction")),
                textValue(agent.get("division")),
                parcours,
                diplomeRepository.findByEmployeId(employeId).stream()
                        .map(d -> new ProfilAgentPersonnelDto.Diplome(
                                textValue(d.get("niveau")),
                                textValue(d.get("domaine")),
                                textValue(d.get("etablissement")),
                                dateValue(d.get("date_obtention")),
                                textValue(d.get("mention")),
                                d.get("principal") instanceof Boolean principal ? principal : null))
                        .toList(),
                competencesEtFormations(employeId),
                chefs(employeId),
                utilisateurRepository.roleDe(utilisateurId).orElse(null)
        );
    }

    /**
     * Langues (et niveau), compétences et formations continues de l'agent ;
     * la situation familiale n'est pas reprise. null si le service est absent (tests).
     */
    private Map<String, Object> competencesEtFormations(Integer employeId) {
        if (profilComplementaire == null) {
            return null;
        }
        Map<String, Object> complement = profilComplementaire.lire(employeId);
        Map<String, Object> resultat = new LinkedHashMap<>();
        resultat.put("langues", complement.get("langues"));
        resultat.put("competences", complement.get("competences"));
        resultat.put("formations", complement.get("formations"));
        return resultat;
    }

    /** Ce qu'il faut pour distinguer deux homonymes, sans donnée personnelle. */
    private static Map<String, Object> candidat(Map<String, Object> agent) {
        Map<String, Object> candidat = new LinkedHashMap<>();
        candidat.put("matricule", agent.get("matricule"));
        candidat.put("nom", agent.get("nom"));
        candidat.put("prenom", agent.get("prenom"));
        candidat.put("poste", agent.get("poste"));
        candidat.put("service", agent.get("service"));
        return candidat;
    }

    private Map<String, Object> formatCareerStep(Map<String, Object> situation) {
        Map<String, Object> etape = new LinkedHashMap<>();
        etape.put("id", situation.get("id"));
        etape.put("dateDebut", situation.get("date_debut"));
        etape.put("dateFin", situation.get("date_fin"));
        etape.put("categorie", situation.get("categorie_code"));
        etape.put("classe", situation.get("classe_libelle"));
        etape.put("classeOrdre", situation.get("classe_ordre"));
        etape.put("echelon", situation.get("echelon_ordre"));
        etape.put("dureeMinAnnees", situation.get("echelon_duree_min"));
        etape.put("gradeCode", situation.get("grade_code"));
        etape.put("grade", situation.get("grade_libelle"));
        return etape;
    }

    private ProfilAgentPersonnelDto.EtapeCarriere careerStep(
            Map<String, Object> situation
    ) {
        return new ProfilAgentPersonnelDto.EtapeCarriere(
                dateValue(situation.get("date_debut")),
                dateValue(situation.get("date_fin")),
                textValue(situation.get("categorie_code")),
                textValue(situation.get("classe_libelle")),
                integerValue(situation.get("echelon_ordre"))
        );
    }

    private String textValue(Object value) {
        return value == null ? null : value.toString();
    }

    private Integer integerValue(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    private LocalDate dateValue(Object value) {
        if (value instanceof Date date) {
            return date.toLocalDate();
        }
        if (value instanceof LocalDate date) {
            return date;
        }
        return null;
    }
}
