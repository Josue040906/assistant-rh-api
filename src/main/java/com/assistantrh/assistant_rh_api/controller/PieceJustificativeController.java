package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.repository.UtilisateurRepository;
import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.service.PieceJustificativeService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Pièces justificatives des opérations de carrière. Comptes actifs du Service
 * du Personnel seulement (intercepteur) ; la liste des pièces se modifie par le
 * chef du Service du Personnel.
 */
@RestController
@RequestMapping("/api/pieces-justificatives")
public class PieceJustificativeController {

    private final PieceJustificativeService service;
    private final UtilisateurRepository utilisateurRepository;

    public PieceJustificativeController(PieceJustificativeService service, UtilisateurRepository utilisateurRepository) {
        this.service = service;
        this.utilisateurRepository = utilisateurRepository;
    }

    /** Les pièces d'une opération ; sans opération, toutes les listes (Paramétrage). */
    @GetMapping
    public ResponseEntity<?> lister(@RequestParam(required = false) String operation) {
        try {
            return ResponseEntity.ok(operation == null || operation.isBlank()
                    ? service.listesParOperation()
                    : service.piecesRequises(operation));
        } catch (IllegalArgumentException refus) {
            return ResponseEntity.badRequest().body(Map.of("message", refus.getMessage()));
        }
    }

    /** Remplace la liste d'une opération : {"pieces": [{id?, libelle, obligatoire}]}. */
    @PutMapping("/{operation}")
    public ResponseEntity<?> enregistrerListe(
            @PathVariable String operation,
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE) Integer acteurId,
            @RequestBody Map<String, Object> corps
    ) {
        if (acteurId == null || !utilisateurRepository.estChefActif(acteurId)) {
            return ResponseEntity.status(403).body(Map.of(
                    "message", "Seul le chef du Service du Personnel modifie la liste des pièces."));
        }
        try {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> pieces = corps.get("pieces") instanceof List<?> liste
                    ? (List<Map<String, Object>>) liste : List.of();
            return ResponseEntity.ok(service.enregistrerListe(operation, pieces));
        } catch (IllegalArgumentException | ClassCastException refus) {
            return ResponseEntity.badRequest().body(Map.of("message",
                    refus instanceof IllegalArgumentException ? refus.getMessage() : "La liste envoyée est mal formée."));
        } catch (DataIntegrityViolationException doublon) {
            return ResponseEntity.badRequest().body(Map.of("message",
                    "Deux pièces de cette opération portent le même nom : renommez-en une."));
        }
    }

    /** Le dossier d'une opération : chaque pièce, reçue ou manquante. */
    @GetMapping("/dossier")
    public ResponseEntity<?> dossier(
            @RequestParam Integer employeId,
            @RequestParam String operation,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateEffet
    ) {
        try {
            return ResponseEntity.ok(service.dossier(employeId, operation, dateEffet));
        } catch (IllegalArgumentException refus) {
            return ResponseEntity.badRequest().body(Map.of("message", refus.getMessage()));
        }
    }

    /** Note une opération qui vient d'être enregistrée, avant ses pièces (ou sans aucune). */
    @PostMapping("/operation")
    public ResponseEntity<?> noterOperation(
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE) Integer acteurId,
            @RequestBody Map<String, Object> corps
    ) {
        try {
            Object date = corps.get("dateEffet");
            return ResponseEntity.ok(service.noterOperation(acteurId, entier(corps.get("employeId")),
                    String.valueOf(corps.get("operation")),
                    date == null ? null : LocalDate.parse(String.valueOf(date)),
                    entier(corps.get("documentId")),
                    corps.get("decisionId") instanceof Number n ? n.longValue() : null));
        } catch (IllegalArgumentException | java.time.format.DateTimeParseException refus) {
            return ResponseEntity.badRequest().body(Map.of("message",
                    refus instanceof IllegalArgumentException ? refus.getMessage() : "La date d'effet est invalide."));
        }
    }

    private static Integer entier(Object valeur) {
        return valeur instanceof Number nombre ? nombre.intValue() : null;
    }

    /** Indique une pièce reçue : un fichier (file), ou au dossier papier (papier=true). */
    @PostMapping(value = "/dossier", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> indiquer(
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE) Integer acteurId,
            @RequestParam Integer employeId,
            @RequestParam String operation,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateEffet,
            @RequestParam Integer pieceRequiseId,
            @RequestParam(required = false) Integer documentId,
            @RequestParam(required = false) Long decisionId,
            @RequestParam(defaultValue = "false") boolean papier,
            @RequestParam(value = "file", required = false) MultipartFile file
    ) throws IOException {
        try {
            return ResponseEntity.ok(service.indiquer(acteurId, employeId, operation, dateEffet, pieceRequiseId,
                    documentId, decisionId,
                    file == null ? null : file.getOriginalFilename(),
                    file == null ? null : file.getBytes(), papier));
        } catch (IllegalArgumentException refus) {
            return ResponseEntity.badRequest().body(Map.of("message", refus.getMessage()));
        }
    }

    /** Retire une pièce indiquée par erreur : elle redevient manquante. */
    @DeleteMapping("/dossier/{operationPieceId:\\d+}")
    public ResponseEntity<?> retirer(@PathVariable Integer operationPieceId) {
        try {
            service.retirer(operationPieceId);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException refus) {
            return ResponseEntity.badRequest().body(Map.of("message", refus.getMessage()));
        }
    }

    /** Les opérations auxquelles il manque une pièce obligatoire. */
    @GetMapping("/incompletes")
    public Map<String, Object> incompletes(@RequestParam(required = false) Integer employeId) {
        return service.incompletes(employeId);
    }
}
