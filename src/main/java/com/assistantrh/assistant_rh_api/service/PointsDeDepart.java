package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.DocumentRhRepository;
import com.assistantrh.assistant_rh_api.repository.EmployeRepository;
import com.assistantrh.assistant_rh_api.repository.SituationCarriereRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Le point de départ d'une demande faite à la suite d'une autre demande en cours
 * (ConcurrenceOperations#baseDUneSuite) : la situation que donnera cette demande,
 * à sa date d'effet. Le grade vient de sa situation demandée, la catégorie aussi
 * (reclassement), sinon de sa situation de départ.
 */
@Service
public class PointsDeDepart {

    private final DocumentRhRepository documents;
    private final SituationCarriereRepository situations;
    private final EmployeRepository employes;

    public PointsDeDepart(DocumentRhRepository documents, SituationCarriereRepository situations,
                          EmployeRepository employes) {
        this.documents = documents;
        this.situations = situations;
        this.employes = employes;
    }

    /** La situation de l'agent une fois appliquée la demande baseId, encore en cours. */
    public PointDeDepart apres(Integer employeId, long baseId) {
        Map<String, Object> base = documents.trouverPourCycle(baseId)
                .orElseThrow(() -> new IllegalArgumentException("La demande précédente n'existe plus."));
        Object reference = base.get("reference_document");
        Map<String, Object> donnees = carte(base.get("donnees"));
        Map<String, Object> demandee = carte(donnees.get("situationDemandee"));
        Map<String, Object> depart = carte(donnees.get("situationActuelle"));
        Integer echelonId = premier(entier(demandee.get("echelonId")), entier(depart.get("echelonId")));
        Integer categorieId = premier(entier(demandee.get("categorieId")), entier(depart.get("categorieId")),
                situations.findSituationActuelle(employeId).map(s -> entier(s.get("categorie_id"))).orElse(null));
        LocalDate effet = date(base.get("date_effet"));
        if (echelonId == null || categorieId == null || effet == null) {
            throw new IllegalArgumentException("La demande " + reference
                    + " ne dit pas la situation qu'elle donnera : aucune demande ne peut être faite à sa suite.");
        }
        Map<String, Object> situation = situations.situationProjetee(employeId, echelonId, categorieId, effet)
                .orElseThrow(() -> new IllegalArgumentException("Le grade que donnera la demande " + reference
                        + " n'existe plus dans la grille."));
        Map<String, Object> employe = new HashMap<>(employes.findById(employeId)
                .orElseThrow(() -> new IllegalArgumentException("L'agent demandé n'existe pas.")));
        situations.classificationCategorie(categorieId).ifPresent(employe::putAll);
        employe.put("type_emploi", situation.get("type_emploi"));

        Map<String, Object> suiteDe = new LinkedHashMap<>();
        suiteDe.put("documentId", baseId);
        suiteDe.put("reference", reference);
        suiteDe.put("operation", base.get("type_code"));
        suiteDe.put("dateEffet", effet.toString());
        return new PointDeDepart(situation, employe, suiteDe);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> carte(Object valeur) {
        return valeur instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private static Integer premier(Integer... valeurs) {
        return Stream.of(valeurs).filter(Objects::nonNull).findFirst().orElse(null);
    }

    private static Integer entier(Object valeur) {
        if (valeur instanceof Number nombre) {
            return nombre.intValue();
        }
        return valeur == null || valeur.toString().isBlank() ? null : Integer.valueOf(valeur.toString());
    }

    private static LocalDate date(Object valeur) {
        if (valeur instanceof java.sql.Date sql) {
            return sql.toLocalDate();
        }
        if (valeur instanceof LocalDate jour) {
            return jour;
        }
        return valeur == null ? null : LocalDate.parse(valeur.toString());
    }
}
