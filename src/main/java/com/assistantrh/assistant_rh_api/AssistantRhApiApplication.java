package com.assistantrh.assistant_rh_api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class AssistantRhApiApplication {

	public static void main(String[] args) {
		SpringApplication application = new SpringApplication(AssistantRhApiApplication.class);
		// Le fuseau de SYGPERS est fixé avant tout composant et toute connexion à la base.
		application.addListeners(new com.assistantrh.assistant_rh_api.config.FuseauHoraire());
		application.run(args);
	}

}
