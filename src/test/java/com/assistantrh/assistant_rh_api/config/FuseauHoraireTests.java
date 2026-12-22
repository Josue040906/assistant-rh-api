package com.assistantrh.assistant_rh_api.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.time.ZoneId;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FuseauHoraireTests {

    private final TimeZone avant = TimeZone.getDefault();

    @AfterEach
    void remettreLeFuseau() {
        TimeZone.setDefault(avant);
    }

    @Test
    void unServeurEnUtcCompteQuandMemeALHeureDeMadagascar() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        FuseauHoraire.appliquer(new MockEnvironment());

        assertEquals(ZoneId.of("Indian/Antananarivo"), TimeZone.getDefault().toZoneId());
    }

    @Test
    void leFuseauSeRegleParSygpersFuseau() {
        FuseauHoraire.appliquer(new MockEnvironment().withProperty(FuseauHoraire.PROPRIETE, "Europe/Paris"));

        assertEquals(ZoneId.of("Europe/Paris"), TimeZone.getDefault().toZoneId());
    }
}
