package com.assistantrh.assistant_rh_api.service;

import com.assistantrh.assistant_rh_api.repository.DivisionRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/** Créer, modifier et supprimer les divisions d'un service. */
@Service
public class DivisionService {

    private final DivisionRepository repository;

    public DivisionService(DivisionRepository repository) {
        this.repository = repository;
    }

    public List<Map<String, Object>> lister(Long serviceId) {
        return repository.lister(serviceId);
    }

    public Map<String, Object> trouver(Long id) {
        return repository.trouver(id);
    }

    public Map<String, Object> creer(String code, String nom, String description, Long serviceId) {
        verifier(code, nom, serviceId);
        return repository.creer(code.trim().toUpperCase(java.util.Locale.ROOT), nom.trim(), texte(description), serviceId);
    }

    public Map<String, Object> modifier(Long id, String code, String nom, String description, Long serviceId) {
        verifier(code, nom, serviceId);
        if (repository.trouver(id) == null) {
            return null;
        }
        return repository.modifier(id, code.trim().toUpperCase(java.util.Locale.ROOT), nom.trim(), texte(description),
                serviceId);
    }

    public boolean supprimer(Long id) {
        return repository.trouver(id) != null && repository.supprimer(id);
    }

    private static void verifier(String code, String nom, Long serviceId) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("Le code de la division est obligatoire.");
        }
        if (code.trim().length() > 20) {
            throw new IllegalArgumentException("Le code de la division ne doit pas dépasser 20 caractères.");
        }
        if (nom == null || nom.isBlank()) {
            throw new IllegalArgumentException("Le nom de la division est obligatoire.");
        }
        if (nom.trim().length() > 200) {
            throw new IllegalArgumentException("Le nom de la division ne doit pas dépasser 200 caractères.");
        }
        if (serviceId == null) {
            throw new IllegalArgumentException("Choisissez le service de la division.");
        }
    }

    private static String texte(String valeur) {
        return valeur == null || valeur.isBlank() ? null : valeur.trim();
    }
}
