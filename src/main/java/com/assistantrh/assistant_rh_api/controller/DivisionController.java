package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.service.DivisionService;
import com.assistantrh.assistant_rh_api.service.ResponsableService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Les divisions d'un service, et la désignation du chef de chaque structure
 * (direction, service, division). Lecture : tout compte SPERS ; modification :
 * chef SPERS (règle des référentiels d'organisation).
 */
@RestController
public class DivisionController {

    private final DivisionService divisions;
    private final ResponsableService responsables;

    public DivisionController(DivisionService divisions, ResponsableService responsables) {
        this.divisions = divisions;
        this.responsables = responsables;
    }

    @GetMapping("/api/divisions")
    public Map<String, Object> lister(@RequestParam(required = false) Long serviceId) {
        List<Map<String, Object>> lignes = divisions.lister(serviceId);
        Map<String, Object> reponse = new LinkedHashMap<>();
        reponse.put("value", lignes);
        reponse.put("Count", lignes.size());
        return reponse;
    }

    @GetMapping("/api/divisions/{id:\\d+}")
    public ResponseEntity<?> trouver(@PathVariable Long id) {
        Map<String, Object> division = divisions.trouver(id);
        return division == null ? introuvable() : ResponseEntity.ok(division);
    }

    @PostMapping("/api/divisions")
    public ResponseEntity<?> creer(@RequestBody DivisionRequest requete) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED).body(
                    divisions.creer(requete.code(), requete.nom(), requete.description(), requete.serviceId()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (DataIntegrityViolationException e) {
            return conflit("Impossible de créer cette division. Vérifiez que le code est unique et que le service existe.");
        }
    }

    @PutMapping("/api/divisions/{id:\\d+}")
    public ResponseEntity<?> modifier(@PathVariable Long id, @RequestBody DivisionRequest requete) {
        try {
            Map<String, Object> division = divisions.modifier(id, requete.code(), requete.nom(),
                    requete.description(), requete.serviceId());
            return division == null ? introuvable() : ResponseEntity.ok(division);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (DataIntegrityViolationException e) {
            return conflit("Impossible de modifier cette division. Le code doit être unique ; pour la changer de "
                    + "service, déplacez d'abord ses postes.");
        }
    }

    @DeleteMapping("/api/divisions/{id:\\d+}")
    public ResponseEntity<?> supprimer(@PathVariable Long id) {
        try {
            return divisions.supprimer(id) ? ResponseEntity.noContent().build() : introuvable();
        } catch (DataIntegrityViolationException e) {
            return conflit("Cette division ne peut pas être supprimée : des postes y sont encore rattachés.");
        }
    }

    /** Désigne le poste du chef (posteId vide : retire la désignation). */
    @PutMapping("/api/{niveau:directions|services|divisions}/{id:\\d+}/responsable")
    public ResponseEntity<?> designer(@PathVariable String niveau, @PathVariable Long id,
            @RequestBody ResponsableRequest requete) {
        try {
            String table = niveau.substring(0, niveau.length() - 1);
            responsables.designer(table, id, requete == null ? null : requete.posteId());
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    private static ResponseEntity<Map<String, String>> introuvable() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Division introuvable."));
    }

    private static ResponseEntity<Map<String, String>> conflit(String message) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", message));
    }

    public record DivisionRequest(String code, String nom, String description, Long serviceId) {}

    public record ResponsableRequest(Long posteId) {}
}
