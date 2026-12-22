package com.assistantrh.assistant_rh_api.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.Environment;

import java.time.ZoneId;
import java.util.TimeZone;

/**
 * Un seul fuseau pour toute l'API : celui de sygpers.fuseau (Madagascar par
 * défaut), fixé avant la création du moindre composant. Ainsi LocalDate.now(),
 * les tâches planifiées et CURRENT_DATE dans PostgreSQL (le pilote JDBC envoie
 * ce fuseau à l'ouverture de chaque connexion) donnent le même jour, quel que
 * soit le fuseau du serveur : sans cela, un serveur en UTC verrait encore
 * « hier » entre 0 h et 3 h à Madagascar.
 */
public class FuseauHoraire implements ApplicationListener<ApplicationEnvironmentPreparedEvent> {

    public static final String PROPRIETE = "sygpers.fuseau";
    public static final String PAR_DEFAUT = "Indian/Antananarivo";

    private static final Logger log = LoggerFactory.getLogger(FuseauHoraire.class);

    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
        appliquer(event.getEnvironment());
    }

    static ZoneId appliquer(Environment environment) {
        ZoneId zone = ZoneId.of(environment.getProperty(PROPRIETE, PAR_DEFAUT));
        TimeZone.setDefault(TimeZone.getTimeZone(zone));
        log.info("Fuseau de SYGPERS : {}", zone);
        return zone;
    }
}
