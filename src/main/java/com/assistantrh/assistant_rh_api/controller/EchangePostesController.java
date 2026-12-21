package com.assistantrh.assistant_rh_api.controller;

import com.assistantrh.assistant_rh_api.security.ApiAuthenticationInterceptor;
import com.assistantrh.assistant_rh_api.service.EchangePostesService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;

/** L'échange de postes entre deux agents : deux demandes de mutation croisées, créées ensemble. */
@RestController
public class EchangePostesController {

    private final EchangePostesService service;

    public EchangePostesController(EchangePostesService service) {
        this.service = service;
    }

    /** Corps : employeId, autreEmployeId, dateEffet (AAAA-MM-JJ), motif, destinataire. */
    @PostMapping("/api/documents/echanges-postes")
    public ResponseEntity<?> creer(
            @RequestAttribute(ApiAuthenticationInterceptor.USER_ID_ATTRIBUTE) Integer acteurId,
            @RequestBody Map<String, Object> corps
    ) {
        try {
            Object date = corps.get("dateEffet");
            return ResponseEntity.status(201).body(Map.of("demandes", service.creer(
                    entier(corps.get("employeId")), entier(corps.get("autreEmployeId")),
                    date == null || date.toString().isBlank() ? null : LocalDate.parse(date.toString()),
                    texte(corps.get("motif")), texte(corps.get("destinataire")), acteurId)));
        } catch (IllegalArgumentException refus) {
            return ResponseEntity.badRequest().body(Map.of("message", refus.getMessage()));
        } catch (DateTimeParseException dateInvalide) {
            return ResponseEntity.badRequest().body(Map.of("message", "La date d'effet est invalide (AAAA-MM-JJ)."));
        }
    }

    private static Integer entier(Object valeur) {
        if (valeur instanceof Number nombre) {
            return nombre.intValue();
        }
        return valeur == null || valeur.toString().isBlank() ? null : Integer.valueOf(valeur.toString());
    }

    private static String texte(Object valeur) {
        return valeur == null ? null : valeur.toString();
    }
}
