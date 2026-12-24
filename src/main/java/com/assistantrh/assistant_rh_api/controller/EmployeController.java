package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.dto.AffectationUpdateRequest;
import com.assistantrh.assistant_rh_api.dto.EmployeUpdateRequest;
import com.assistantrh.assistant_rh_api.dto.EmployeCreateRequest;
import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.service.AffectationService;
import com.assistantrh.assistant_rh_api.service.EmployeService;
import com.assistantrh.assistant_rh_api.service.IdempotenceService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/employes")
public class EmployeController {

    private final EmployeService employeService;
    private final AffectationService affectationService;
    private final IdempotenceService idempotenceService;
    private final com.assistantrh.assistant_rh_api.service.ResponsableService responsables;
    private final com.assistantrh.assistant_rh_api.service.DecisionProgrammeeService decisions;

    public EmployeController(
            EmployeService employeService,
            AffectationService affectationService,
            IdempotenceService idempotenceService,
            com.assistantrh.assistant_rh_api.service.ResponsableService responsables,
            com.assistantrh.assistant_rh_api.service.DecisionProgrammeeService decisions
    ) {
        this.decisions = decisions;
        this.employeService = employeService;
        this.affectationService = affectationService;
        this.idempotenceService = idempotenceService;
        this.responsables = responsables;
    }

    @GetMapping
    public List<Map<String, Object>> getAllEmployes() {
        return employeService.getAllEmployes();
    }

    @GetMapping("/recherche")
    public List<Map<String, Object>> rechercherEmployes(
            @RequestParam String query
    ) {
        return employeService.rechercherEmployes(query);
    }

    @GetMapping("/{id:\\d+}")
    public ResponseEntity<Map<String, Object>> getEmployeById(
            @PathVariable Integer id
    ) {
        return employeService
                .getEmployeById(id)
                .map(responsables::avecHierarchie)
                .map(ResponseEntity::ok)
                .orElseGet(
                        () -> ResponseEntity.notFound().build()
                );
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> creerEmploye(
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer authenticatedUserId,
            @RequestBody EmployeCreateRequest request
    ) {
        Integer acteurId = authenticatedUserId;
        // Vérifiée avant la création : une adresse refusée ne laisse pas un agent à moitié créé.
        String email = employeService.validerEmail(request.email(), null);

        Integer employeId =
                employeService.creerEmploye(
                        acteurId,
                        request.matricule(),
                        request.nom(),
                        request.prenom(),
                        request.sexe(),
                        request.adresse(),
                        request.cin(),
                        request.telephone(),
                        request.dateNaissance(),
                        request.lieuNaissance(),
                        request.dateEmbauche(),
                        request.posteId(),
                        request.serviceId(),
                        request.typeEmploiId(),
                        request.categorieId(),
                        request.photo(),
                        request.userId(),
                        request.localiteResidenceId(),
                        request.echelonId()
                );
        if (email != null) {
            employeService.enregistrerEmail(employeId, email);
        }

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(
                        Map.of(
                                "id", employeId,
                                "message",
                                "Agent créé avec succès."
                        )
                );
    }

    /** Idempotency-Key facultatif : un rejeu de la même requête ne réécrit pas. */
    @PutMapping("/{id:\\d+}")
    public ResponseEntity<?> modifierEmploye(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer authenticatedUserId,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody EmployeUpdateRequest request
    ) {
        return idempotenceService.executer(
                authenticatedUserId,
                idempotencyKey,
                "PUT /api/employes/" + id,
                request,
                () -> {
                    employeService.modifierEmploye(
                            id,
                            authenticatedUserId,
                            request.nom(),
                            request.prenom(),
                            request.sexe(),
                            request.adresse(),
                            request.cin(),
                            request.telephone(),
                            request.dateNaissance(),
                            request.lieuNaissance(),
                            request.localiteResidenceId(),
                            Boolean.TRUE.equals(request.effacerLocaliteResidence())
                    );
                    // Absent de la requête (ancien client, Band'IAkam) : l'adresse reste.
                    if (request.email() != null) {
                        employeService.enregistrerEmail(id, request.email());
                    }
                    return ResponseEntity.ok(Map.of(
                            "id", id,
                            "message", "Agent modifié avec succès."
                    ));
                }
        );
    }

    @PutMapping("/{id:\\d+}/affectation")
    public ResponseEntity<Map<String, Object>> modifierAffectation(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer authenticatedUserId,
            @RequestBody AffectationUpdateRequest request
    ) {
        String reference = com.assistantrh.assistant_rh_api.service.DecisionSignee.texte(request.signataire());
        Map<String, Object> donnees = new java.util.HashMap<>();
        donnees.put("posteId", request.posteId());
        donnees.put("serviceId", request.serviceId());
        donnees.put("observation", request.observation());
        // Lu avant la mutation : appliquée aujourd'hui, elle change le poste actuel.
        java.util.Optional<String> descente = affectationService.annonceDescente(id, request.posteId(),
                request.dateEffet() == null ? decisions.aujourdhui() : request.dateEffet());
        Map<String, Object> resultat = new java.util.LinkedHashMap<>(decisions.decider("MUTATION", id,
                authenticatedUserId, request.dateEffet(), reference, donnees, () -> {
                    affectationService.modifierAffectation(id, authenticatedUserId, request.posteId(),
                            request.serviceId(), decisions.aujourdhui(), reference,
                            request.observation());
                    return Map.of("id", id, "message", "Affectation modifiée avec succès.");
                }));
        descente.ifPresent(avertissement -> {
            resultat.put("avertissement", avertissement);
            affectationService.notifierDescente(id, authenticatedUserId, request.posteId(), avertissement);
        });
        return ResponseEntity.ok(resultat);
    }

    /** Avant de confirmer une mutation : l'agent descendrait-il de niveau ? */
    @GetMapping("/{id:\\d+}/affectation/avertissement")
    public Map<String, Object> avertissementMutation(@PathVariable Integer id, @RequestParam Integer posteId) {
        Map<String, Object> reponse = new java.util.HashMap<>();
        reponse.put("avertissement", affectationService.avertissementDescente(id, posteId).orElse(null));
        return reponse;
    }

    @GetMapping("/{id:\\d+}/affectation")
    public ResponseEntity<Map<String, Object>> getAffectationActuelle(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer acteurId
    ) {
        Map<String, Object> affectation =
                affectationService.getAffectationActuelle(id, acteurId);

        if (affectation == null) {
            return ResponseEntity.notFound().build();
        }

        return ResponseEntity.ok(affectation);
    }

    @GetMapping("/{id:\\d+}/affectations")
    public List<Map<String, Object>> getHistoriqueAffectations(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer acteurId
    ) {
        return affectationService.getHistorique(id, acteurId);
    }

    @PostMapping(
            value = "/{id:\\d+}/photo",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ResponseEntity<Map<String, Object>> uploaderPhoto(
            @PathVariable Integer id,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer authenticatedUserId,
            @RequestParam("file") MultipartFile file
    ) {
        String photoPath =
                employeService.enregistrerPhoto(
                        id,
                        authenticatedUserId,
                        file
                );

        return ResponseEntity.ok(
                Map.of(
                        "id", id,
                        "photo", photoPath,
                        "message",
                        "Photo enregistrée avec succès."
                )
        );
    }
}
