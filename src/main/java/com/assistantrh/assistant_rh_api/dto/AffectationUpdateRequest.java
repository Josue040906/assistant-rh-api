package com.assistantrh.assistant_rh_api.dto;

import java.time.LocalDate;

public record AffectationUpdateRequest(
        Integer acteurId,
        Integer posteId,
        Integer serviceId,
        String lieuTravail,
        LocalDate dateEffet,
        String signataire,
        String observation
) {}