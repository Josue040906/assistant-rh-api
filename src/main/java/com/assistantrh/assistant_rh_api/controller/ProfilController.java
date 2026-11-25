package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.service.EmployeService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/profil")
public class ProfilController {

    private final EmployeService employeService;
    private final com.assistantrh.assistant_rh_api.service.ResponsableService responsables;

    public ProfilController(EmployeService employeService,
            com.assistantrh.assistant_rh_api.service.ResponsableService responsables) {
        this.employeService = employeService;
        this.responsables = responsables;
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
