package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.model.Document;
import com.assistantrh.assistant_rh_api.repository.AffectationRepository;
import com.assistantrh.assistant_rh_api.repository.DocumentRhRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * L'échange de postes entre deux agents : deux demandes de mutation croisées, à la
 * même date, créées ensemble (chacune compte le départ de l'autre). Acceptées, elles
 * s'appliquent ensemble à leur date (DecisionProgrammeeService.appliquerEcheances).
 */
@Service
public class EchangePostesService {

    private final DocumentRhService documents;
    private final DocumentRhRepository documentRhRepository;
    private final AffectationRepository affectations;

    public EchangePostesService(DocumentRhService documents, DocumentRhRepository documentRhRepository,
                                AffectationRepository affectations) {
        this.documents = documents;
        this.documentRhRepository = documentRhRepository;
        this.affectations = affectations;
    }

    /** Crée les deux demandes, ou aucune. Rend les deux demandes créées. */
    @Transactional
    public List<Document> creer(Integer employeId, Integer autreEmployeId, LocalDate dateEffet,
                                String motif, String destinataire, Integer auteurId) {
        if (employeId == null || autreEmployeId == null) {
            throw new IllegalArgumentException("Les deux agents de l'échange sont obligatoires.");
        }
        if (Objects.equals(employeId, autreEmployeId)) {
            throw new IllegalArgumentException("Un échange de postes se fait entre deux agents différents.");
        }
        if (dateEffet == null) {
            throw new IllegalArgumentException("La date d'effet de l'échange est obligatoire.");
        }
        if (!dateEffet.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("La date d'effet d'un échange doit être à venir : "
                    + "les deux mutations s'appliquent ensemble ce jour-là.");
        }
        Map<String, Object> premier = affectationActuelle(employeId);
        Map<String, Object> second = affectationActuelle(autreEmployeId);
        if (Objects.equals(entier(premier.get("poste_id")), entier(second.get("poste_id")))) {
            throw new IllegalArgumentException("Les deux agents occupent déjà le même poste : rien à échanger.");
        }
        int niveauPremier = affectations.niveauDuPoste(entier(premier.get("poste_id")));
        int niveauSecond = affectations.niveauDuPoste(entier(second.get("poste_id")));
        if (niveauPremier != niveauSecond) {
            throw new IllegalArgumentException("Un échange de postes se fait entre deux postes du même niveau : « "
                    + premier.get("poste") + " » est un poste " + NiveauPoste.deLibelle(niveauPremier) + ", « "
                    + second.get("poste") + " » un poste " + NiveauPoste.deLibelle(niveauSecond) + ".");
        }
        Integer typeMutation = documentRhRepository.idTypeDocument("MUTATION")
                .orElseThrow(() -> new IllegalStateException("Le type de document MUTATION n'existe pas."));
        String raison = motif == null || motif.isBlank() ? "Échange de postes" : motif.trim();
        List<Document> crees = new ArrayList<>();
        affectations.pendantUnEchange(Set.of(employeId, autreEmployeId), () -> {
            crees.add(documents.creerDocumentMetier(typeMutation, employeId, destinataire,
                    donnees(second, dateEffet, raison), null, auteurId));
            crees.add(documents.creerDocumentMetier(typeMutation, autreEmployeId, destinataire,
                    donnees(premier, dateEffet, raison), null, auteurId));
        });
        return crees;
    }

    private Map<String, Object> affectationActuelle(Integer employeId) {
        Map<String, Object> actuelle = affectations.findActiveByEmployeId(employeId);
        if (actuelle == null || actuelle.get("poste_id") == null) {
            throw new IllegalArgumentException("Un agent de l'échange n'a pas de poste en cours.");
        }
        return actuelle;
    }

    /** La demande d'un agent : le poste et le service de l'autre, à la même date. */
    private static Map<String, Object> donnees(Map<String, Object> vise, LocalDate dateEffet, String motif) {
        Map<String, Object> donnees = new HashMap<>();
        donnees.put("posteSouhaiteId", entier(vise.get("poste_id")));
        donnees.put("serviceSouhaiteId", entier(vise.get("service_id")));
        donnees.put("dateEffetSouhaitee", dateEffet.toString());
        donnees.put("motif", motif);
        return donnees;
    }

    private static Integer entier(Object valeur) {
        return valeur instanceof Number nombre ? nombre.intValue() : null;
    }
}
