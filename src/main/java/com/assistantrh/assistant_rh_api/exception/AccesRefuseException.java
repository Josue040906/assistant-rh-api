package com.assistantrh.assistant_rh_api.exception;

/**
 * L'utilisateur connecté n'a pas le droit de faire cette opération : réponse 403.
 * Elle reste une IllegalArgumentException pour le code qui l'attrape déjà
 * (une décision programmée qui échoue garde sa raison, par exemple).
 */
public class AccesRefuseException extends IllegalArgumentException {

    public AccesRefuseException(String message) {
        super(message);
    }
}
