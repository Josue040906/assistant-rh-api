package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.OrganisationRepository;
import com.assistantrh.assistant_rh_api.repository.ResponsableRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Service
public class OrganisationService {

    private final OrganisationRepository repository;
    private final ResponsableRepository responsables;

    public OrganisationService(OrganisationRepository repository, ResponsableRepository responsables) {
        this.repository = repository;
        this.responsables = responsables;
    }

    public Object executer(
            String operation,
            Long id,
            Long directionId,
            Long serviceId,
            String query
    ) {
        return executer(operation, id, directionId, serviceId, null, query);
    }

    public Object executer(
            String operation,
            Long id,
            Long directionId,
            Long serviceId,
            Long divisionId,
            String query
    ) {
        if (operation == null || operation.isBlank()) {
            throw new IllegalArgumentException("L'opération est obligatoire.");
        }

        return switch (operation.trim().toUpperCase(Locale.ROOT)) {
            case "LIST_DIRECTIONS" -> repository.listerDirections(query);
            case "GET_DIRECTION" -> exigerId(id, "direction", id == null ? null : repository.obtenirDirection(id));
            case "LIST_SERVICES" -> repository.listerServices(directionId, query);
            case "GET_SERVICE" -> exigerId(id, "service", id == null ? null : repository.obtenirService(id));
            case "LIST_DIVISIONS" -> repository.listerDivisions(serviceId, query);
            case "GET_DIVISION" -> exigerId(id, "division", id == null ? null : repository.obtenirDivision(id));
            case "LIST_POSTES" -> repository.listerPostes(serviceId, divisionId, query);
            case "GET_POSTE" -> exigerId(id, "poste", id == null ? null : repository.obtenirPoste(id));
            case "GET_HIERARCHY" -> repository.obtenirHierarchie(directionId);
            case "GET_RESPONSIBLE", "LIST_RESPONSIBLES" ->
                    repository.listerResponsables(directionId, serviceId, divisionId);
            case "COUNT_DIRECTIONS" -> resultatCompteur("nombre_directions", repository.compterDirections());
            case "COUNT_SERVICES" -> resultatCompteur("nombre_services", repository.compterServices(directionId));
            case "COUNT_DIVISIONS" ->
                    resultatCompteur("nombre_divisions", repository.compterDivisions(directionId, serviceId));
            case "COUNT_POSTES" -> resultatCompteur("nombre_postes", repository.compterPostes(directionId, serviceId));
            case "COUNT_EMPLOYEES_BY_STRUCTURE" ->
                    resultatCompteur("nombre_agents", repository.compterEmployes(directionId, serviceId, divisionId));
            case "GET_EMPLOYEE_SUPERVISION" -> {
                if (id == null) {
                    throw new IllegalArgumentException("L'identifiant de l'agent est obligatoire.");
                }
                yield responsables.chefsDe(Math.toIntExact(id));
            }
            default -> throw new IllegalArgumentException("Opération d'organisation inconnue : " + operation);
        };
    }

    /**
     * La DGBF, en haut de l'organigramme : son sigle, son nom et son Directeur
     * Général (poste et titulaire, ou poste libre). Vide si elle n'est pas enregistrée.
     */
    public Map<String, Object> directionGenerale() {
        Map<String, Object> resultat = new LinkedHashMap<>();
        responsables.directeurGeneral().ifPresent(dg -> {
            resultat.put("sigle", dg.get("sigle"));
            resultat.put("nom", dg.get("organisation"));
            if (dg.get("poste_id") == null) {
                resultat.put("chef", null);
                return;
            }
            Map<String, Object> chef = new LinkedHashMap<>();
            chef.put("poste_id", dg.get("poste_id"));
            chef.put("poste", dg.get("poste"));
            chef.put("agent", dg.get("employe_id") == null ? null : agent(dg));
            resultat.put("chef", chef);
        });
        return resultat;
    }

    /**
     * L'organisation complète, de la direction à la division, avec pour chaque
     * structure son chef (poste désigné et titulaire, ou poste libre), son effectif
     * et ses places libres. Le directeur compte dans sa direction, un chef de
     * service dans son service (hors division), les autres agents dans leur division.
     */
    public List<Map<String, Object>> structure() {
        Map<Object, Map<String, Object>> postes = new LinkedHashMap<>();
        for (Map<String, Object> ligne : repository.structurePostes()) {
            Map<String, Object> poste = postes.computeIfAbsent(cle(ligne.get("id")), cle -> {
                Map<String, Object> nouveau = new LinkedHashMap<>();
                nouveau.put("id", ligne.get("id"));
                nouveau.put("intitule", ligne.get("intitule"));
                nouveau.put("service_id", ligne.get("service_id"));
                nouveau.put("division_id", ligne.get("division_id"));
                nouveau.put("places", ((Number) ligne.get("nombre_places")).intValue());
                nouveau.put("dirige_niveau", ligne.get("dirige_niveau"));
                nouveau.put("titulaires", new ArrayList<Map<String, Object>>());
                return nouveau;
            });
            if (ligne.get("employe_id") != null) {
                titulaires(poste).add(agent(ligne));
            }
        }

        List<Map<String, Object>> divisions = repository.structureDivisions();
        List<Map<String, Object>> services = repository.structureServices();
        List<Map<String, Object>> resultat = new ArrayList<>();
        List<Map<String, Object>> directions = new ArrayList<>(repository.structureDirections());
        // Les services rattachés à aucune direction forment un groupe à part, au niveau des directions.
        if (services.stream().anyMatch(service -> service.get("direction_id") == null)) {
            Map<String, Object> groupe = new LinkedHashMap<>();
            groupe.put("id", null);
            groupe.put("nom", "Services non rattachés");
            groupe.put("description", "Services rattachés directement au ministère, hors de toute direction.");
            groupe.put("responsable_poste_id", null);
            directions.add(groupe);
        }
        for (Map<String, Object> direction : directions) {
            Map<String, Object> noeudDirection = noeud(direction, postes);
            noeudDirection.put("non_rattache", direction.get("id") == null);
            List<Map<String, Object>> noeudsServices = new ArrayList<>();
            int effectifDirection = 0;
            int placesLibresDirection = 0;
            for (Map<String, Object> service : services) {
                if (!Objects.equals(cle(service.get("direction_id")), cle(direction.get("id")))) {
                    continue;
                }
                Map<String, Object> noeudService = noeud(service, postes);
                noeudService.put("code", service.get("code"));
                List<Map<String, Object>> noeudsDivisions = new ArrayList<>();
                for (Map<String, Object> division : divisions) {
                    if (!Objects.equals(cle(division.get("service_id")), cle(service.get("id")))) {
                        continue;
                    }
                    Map<String, Object> noeudDivision = noeud(division, postes);
                    noeudDivision.put("code", division.get("code"));
                    compter(noeudDivision, postes.values().stream()
                            .filter(p -> Objects.equals(cle(p.get("division_id")), cle(division.get("id")))).toList());
                    noeudsDivisions.add(noeudDivision);
                }
                // Le service compte tous ses postes, sauf celui d'un directeur ou du
                // Directeur Général qui y est rattaché.
                compter(noeudService, postes.values().stream()
                        .filter(p -> Objects.equals(cle(p.get("service_id")), cle(service.get("id"))))
                        .filter(p -> !"DIRECTION".equals(p.get("dirige_niveau"))
                                && !"GENERALE".equals(p.get("dirige_niveau")))
                        .toList());
                noeudService.put("divisions", noeudsDivisions);
                noeudsServices.add(noeudService);
                effectifDirection += (Integer) noeudService.get("effectif");
                placesLibresDirection += (Integer) noeudService.get("places_libres");
            }
            Object posteDirecteur = direction.get("responsable_poste_id");
            Map<String, Object> posteDuDirecteur = posteDirecteur == null ? null : postes.get(cle(posteDirecteur));
            if (posteDuDirecteur != null) {
                effectifDirection += titulaires(posteDuDirecteur).size();
                placesLibresDirection += Math.max(0, (Integer) posteDuDirecteur.get("places")
                        - titulaires(posteDuDirecteur).size());
            }
            noeudDirection.put("effectif", effectifDirection);
            noeudDirection.put("places_libres", placesLibresDirection);
            noeudDirection.put("services", noeudsServices);
            resultat.add(noeudDirection);
        }
        return resultat;
    }

    /** Une structure et son chef : le poste désigné, son titulaire, ou « poste libre ». */
    private static Map<String, Object> noeud(Map<String, Object> structure, Map<Object, Map<String, Object>> postes) {
        Map<String, Object> noeud = new LinkedHashMap<>();
        noeud.put("id", structure.get("id"));
        noeud.put("nom", structure.get("nom"));
        noeud.put("description", structure.get("description"));
        Map<String, Object> poste = structure.get("responsable_poste_id") == null ? null
                : postes.get(cle(structure.get("responsable_poste_id")));
        if (poste == null) {
            noeud.put("chef", null);
        } else {
            Map<String, Object> chef = new LinkedHashMap<>();
            chef.put("poste_id", poste.get("id"));
            chef.put("poste", poste.get("intitule"));
            chef.put("agent", titulaires(poste).isEmpty() ? null : titulaires(poste).get(0));
            noeud.put("chef", chef);
        }
        return noeud;
    }

    private static void compter(Map<String, Object> noeud, List<Map<String, Object>> postes) {
        int effectif = 0;
        int places = 0;
        int libres = 0;
        for (Map<String, Object> poste : postes) {
            int occupes = titulaires(poste).size();
            int nombre = (Integer) poste.get("places");
            effectif += occupes;
            places += nombre;
            libres += Math.max(0, nombre - occupes);
        }
        noeud.put("effectif", effectif);
        noeud.put("postes", postes.size());
        noeud.put("places", places);
        noeud.put("places_libres", libres);
    }

    private static Map<String, Object> agent(Map<String, Object> ligne) {
        Map<String, Object> agent = new LinkedHashMap<>();
        agent.put("id", ligne.get("employe_id"));
        agent.put("nom", ligne.get("nom"));
        agent.put("prenom", ligne.get("prenom"));
        agent.put("matricule", ligne.get("matricule"));
        agent.put("photo", ligne.get("photo"));
        return agent;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> titulaires(Map<String, Object> poste) {
        return (List<Map<String, Object>>) poste.get("titulaires");
    }

    private static Object cle(Object valeur) {
        return valeur instanceof Number nombre ? nombre.longValue() : valeur;
    }

    private Object exigerId(Long id, String type, Map<String, Object> resultat) {
        if (id == null) {
            throw new IllegalArgumentException("L'identifiant " + ("division".equals(type) || "direction".equals(type)
                    ? "de la " : "du ") + type + " est obligatoire.");
        }
        if (resultat == null) {
            throw new RessourceOrganisationIntrouvableException(
                    ("division".equals(type) || "direction".equals(type) ? "Aucune " : "Aucun ")
                            + type + " ne correspond à cet identifiant."
            );
        }
        return resultat;
    }

    private Map<String, Object> resultatCompteur(String cle, long valeur) {
        Map<String, Object> resultat = new LinkedHashMap<>();
        resultat.put(cle, valeur);
        return resultat;
    }

    public static class RessourceOrganisationIntrouvableException extends RuntimeException {
        public RessourceOrganisationIntrouvableException(String message) {
            super(message);
        }
    }
}
