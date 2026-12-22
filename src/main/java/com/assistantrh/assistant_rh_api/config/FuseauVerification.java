package com.assistantrh.assistant_rh_api.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Map;

/** Au démarrage : Java et la base comptent-ils le même jour ? Un écart est signalé. */
@Component
public class FuseauVerification {

    private static final Logger log = LoggerFactory.getLogger(FuseauVerification.class);

    private final JdbcTemplate jdbcTemplate;

    public FuseauVerification(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void verifier() {
        try {
            Map<String, Object> base = jdbcTemplate.queryForMap(
                    "SELECT CURRENT_DATE AS jour, current_setting('TimeZone') AS fuseau");
            LocalDate jourJava = LocalDate.now();
            LocalDate jourBase = ((java.sql.Date) base.get("jour")).toLocalDate();
            if (jourJava.equals(jourBase)) {
                log.info("Jour de SYGPERS : {} (Java et base, fuseau {})", jourJava, base.get("fuseau"));
            } else {
                log.warn("Java compte le {} mais la base le {} (fuseau de session {}) : vérifiez sygpers.fuseau.",
                        jourJava, jourBase, base.get("fuseau"));
            }
        } catch (RuntimeException erreur) {
            log.warn("Vérification du fuseau impossible : {}", erreur.getMessage());
        }
    }
}
