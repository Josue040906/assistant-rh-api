package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.exception.ProfilAgentAmbiguException;
import com.assistantrh.assistant_rh_api.dto.ProfilAgentPersonnelDto;
import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.service.EmployeService;
import com.assistantrh.assistant_rh_api.service.ProfilAgentService;
import com.assistantrh.assistant_rh_api.service.ResponsableService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

/**
 * Les profils : celui de l'utilisateur connecté (lecture, modification,
 * photo) et celui d'un agent désigné par son identité exacte.
 */
@RestController
@RequestMapping("/api/profil")
public class ProfilController {

    private final EmployeService employeService;
    private final ResponsableService responsables;
    private final ProfilAgentService profilAgentService;

    public ProfilController(
            EmployeService employeService,
            ResponsableService responsables,
            ProfilAgentService profilAgentService
    ) {
        this.employeService = employeService;
        this.responsables = responsables;
        this.profilAgentService = profilAgentService;
    }

    /**
     * Profil d'une identité exacte (matricule ou nom complet). 404 si aucune
     * correspondance ; 409 (ProfilAgentAmbiguException) si plusieurs homonymes.
     */
    @GetMapping("/agent")
    public ResponseEntity<Map<String, Object>> obtenirProfilAgent(@RequestParam String query) {
        return profilAgentService.obtenirProfilAgent(query)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of(
                        "code", "AGENT_INTROUVABLE",
                        "message", "Aucun agent ne correspond exactement à « "
                                + query.trim() + " ». Indiquez son matricule ou son "
                                + "nom complet, ou recherchez-le d'abord."
                )));
    }

    /** Le profil professionnel de l'utilisateur connecté, sans données personnelles. */
    @GetMapping("/agent/mon-profil")
    public ProfilAgentPersonnelDto obtenirMonProfilAgent(
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE) Integer utilisateurId
    ) {
        return profilAgentService.obtenirMonProfilAgent(utilisateurId);
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> getProfil(
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer authenticatedUserId,
            @RequestParam Integer userId
    ) {
        if (!authenticatedUserId.equals(userId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        Optional<Map<String, Object>> profil =
                employeService.getProfilByUserId(authenticatedUserId);

        if (profil.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        return ResponseEntity.ok(responsables.avecHierarchie(profil.get()));
    }

    @PutMapping
    public ResponseEntity<Map<String, Object>> modifierProfil(
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer authenticatedUserId,
            @RequestBody ProfilUpdateRequest request
    ) {
        if (request.userId() != null
                && !authenticatedUserId.equals(request.userId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        employeService.modifierProfil(
                authenticatedUserId,
                request.nom(),
                request.prenom(),
                request.sexe(),
                request.cin(),
                request.dateNaissance(),
                request.lieuNaissance(),
                request.adresse(),
                request.telephone(),
                request.localiteResidenceId(),
                Boolean.TRUE.equals(request.effacerLocaliteResidence())
        );
        if (request.email() != null) {
            employeService.getEmployeByUserId(authenticatedUserId)
                    .map(agent -> ((Number) agent.get("id")).intValue())
                    .ifPresent(employeId -> employeService.enregistrerEmail(employeId, request.email()));
        }

        return ResponseEntity.ok(
                Map.of(
                        "userId", authenticatedUserId,
                        "message", "Profil modifié avec succès."
                )
        );
    }

    @PostMapping(value = "/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> uploaderPhotoProfil(
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE)
            Integer authenticatedUserId,
            @RequestParam Integer userId,
            @RequestParam("file") MultipartFile file
    ) {
        if (!authenticatedUserId.equals(userId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        String photoPath = employeService.enregistrerPhotoProfil(
                authenticatedUserId,
                file
        );
        return ResponseEntity.ok(
                Map.of(
                        "userId", authenticatedUserId,
                        "photo", photoPath,
                        "message", "Photo enregistrée avec succès."
                )
        );
    }

    public record ProfilUpdateRequest(
            Integer userId,
            String nom,
            String prenom,
            String sexe,
            String cin,
            LocalDate dateNaissance,
            String lieuNaissance,
            String adresse,
            String telephone,
            Long localiteResidenceId,
            Boolean effacerLocaliteResidence,
            // Absent : inchangé ; vide : effacé.
            String email
    ) {}
}
