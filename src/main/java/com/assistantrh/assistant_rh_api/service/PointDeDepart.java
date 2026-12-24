package com.assistantrh.assistant_rh_api.service;

import java.util.Map;

/**
 * La situation d'où part une opération sur le grade : celle que l'agent aura quand
 * une demande déjà en cours aura produit son effet (demande « à la suite »).
 *
 * @param situation la situation de carrière, avec les colonnes de la situation actuelle
 * @param employe   la fiche de l'agent, sa catégorie et son corps mis à jour
 * @param suiteDe   la demande dont celle-ci est la suite (documentId, reference,
 *                  operation, dateEffet), gardée dans les données de la nouvelle demande
 */
public record PointDeDepart(Map<String, Object> situation, Map<String, Object> employe,
                            Map<String, Object> suiteDe) {
}
