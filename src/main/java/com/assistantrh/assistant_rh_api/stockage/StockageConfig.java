package com.assistantrh.assistant_rh_api.stockage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

/**
 * Le stockage des fichiers : le dossier uploads/ de l'application (sur le
 * serveur, à placer sur un volume persistant).
 */
@Configuration
public class StockageConfig {

    private static final Logger LOG = LoggerFactory.getLogger(StockageConfig.class);

    @Bean
    public StockageFichiers stockageFichiers() {
        StockageFichiers stockage = new StockageLocal(Path.of("uploads"));
        LOG.info("Stockage des fichiers : {}", stockage.description());
        return stockage;
    }
}
