package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.ResponsableRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Désigner le chef d'une direction, d'un service ou d'une division, c'est choisir
 * le poste de son responsable ; le chef est ensuite l'agent qui occupe ce poste.
 * Le poste doit être là où il dirige : dans la division pour un chef de division,
 * dans le service (hors division) pour un chef de service, dans un service de la
 * direction (hors division) pour un directeur.
 */
@Service
public class ResponsableService {

    private final ResponsableRepository repository;

    public ResponsableService(ResponsableRepository repository) {
        this.repository = repository;
    }

    public List<Map<String, Object>> chefsDe(Integer employeId) {
        return employeId == null ? List.of() : repository.chefsDe(employeId);
    }

    public List<Map<String, Object>> dirigePar(Integer employeId) {
        return employeId == null ? List.of() : repository.dirigePar(employeId);
    }

    /**
     * La fiche d'un agent complétée de sa place dans l'organisation : ses chefs
     * (« chefs », du plus proche au plus haut) et ce qu'il dirige lui-même (« dirige »).
     */
    public Map<String, Object> avecHierarchie(Map<String, Object> agent) {
        Map<String, Object> fiche = new java.util.LinkedHashMap<>(agent);
        Integer id = agent.get("id") instanceof Number nombre ? nombre.intValue() : null;
        fiche.put("chefs", chefsDe(id));
        fiche.put("dirige", dirigePar(id));
        return fiche;
    }

    /**
     * Désigne le poste du responsable (posteId null : retire la désignation).
     * table : direction, service ou division.
     */
    @Transactional
    public void designer(String table, Long structureId, Long posteId) {
        if (structureId == null || !repository.structureExiste(table, structureId)) {
            throw new IllegalArgumentException("Cette structure n'existe pas.");
        }
        if (posteId != null) {
            Map<String, Object> poste = repository.rattachement(posteId);
            if (poste == null) {
                throw new IllegalArgumentException("Le poste choisi n'existe pas.");
            }
            verifierRattachement(table, structureId, poste);
            Long actuel = repository.posteResponsable(table, structureId);
            if (poste.get("dirige_deja") != null && !Objects.equals(actuel, posteId)) {
                throw new IllegalArgumentException("Le poste « " + poste.get("intitule")
                        + " » est déjà celui du responsable de « " + poste.get("dirige_deja") + " ».");
            }
            // Un stagiaire ou un contractuel ne dirige pas (type_emploi.peut_diriger).
            repository.occupantNePouvantDiriger(posteId).ifPresent(occupant -> {
                throw new IllegalArgumentException("Ce poste est occupé par " + occupant
                        + " : un agent de ce type ne peut pas diriger. Affectez-le d'abord ailleurs.");
            });
        }
        repository.designer(table, structureId, posteId);
    }

    private static void verifierRattachement(String table, Long structureId, Map<String, Object> poste) {
        boolean sansDivision = poste.get("division_id") == null;
        boolean coherent = switch (table) {
            case "division" -> memeId(poste.get("division_id"), structureId);
            case "service" -> memeId(poste.get("service_id"), structureId) && sansDivision;
            default -> memeId(poste.get("direction_id"), structureId) && sansDivision;
        };
        if (!coherent) {
            throw new IllegalArgumentException(switch (table) {
                case "division" -> "Le chef d'une division occupe un poste de cette division.";
                case "service" -> "Le chef d'un service occupe un poste de ce service, rattaché à aucune division.";
                default -> "Le directeur occupe un poste d'un service de sa direction, rattaché à aucune division.";
            });
        }
    }

    private static boolean memeId(Object valeur, Long id) {
        return valeur instanceof Number nombre && nombre.longValue() == id;
    }
}
