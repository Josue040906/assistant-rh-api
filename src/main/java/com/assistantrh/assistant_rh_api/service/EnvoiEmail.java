package com.assistantrh.assistant_rh_api.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * L'expédition d'un e-mail. Trois façons, choisies selon la configuration :
 * <ol>
 *   <li>Brevo (API HTTP) si la clé et l'adresse d'expéditeur sont remplies ;</li>
 *   <li>sinon SMTP si un serveur est indiqué : Mailpit en local (localhost, port 1025),
 *       qui garde les e-mails sur le PC, ou plus tard le serveur du ministère ;</li>
 *   <li>sinon mode « journal » : rien ne part, l'envoi est seulement noté.</li>
 * </ol>
 *
 * Configuration (.env) : BREVO_API_KEY, MAIL_EXPEDITEUR_ADRESSE, MAIL_EXPEDITEUR_NOM,
 * MAIL_SMTP_HOTE, MAIL_SMTP_PORT, et si le serveur le demande MAIL_SMTP_UTILISATEUR
 * et MAIL_SMTP_MOT_DE_PASSE.
 */
@Component
public class EnvoiEmail {

    private static final Logger LOG = LoggerFactory.getLogger(EnvoiEmail.class);
    private static final URI BREVO = URI.create("https://api.brevo.com/v3/smtp/email");
    private static final String NOM_PAR_DEFAUT = "SYGPERS – Service du Personnel";
    // Adresse d'expéditeur en SMTP quand aucune n'est indiquée (Mailpit accepte tout).
    private static final String ADRESSE_LOCALE = "sygpers@localhost";

    private final String cle;
    private final String adresseExpediteur;
    private final String nomExpediteur;
    private final ObjectMapper objectMapper;
    private final JavaMailSender smtp;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @Autowired
    public EnvoiEmail(
            @Value("${brevo.api-key:}") String cle,
            @Value("${mail.expediteur.adresse:}") String adresseExpediteur,
            @Value("${mail.expediteur.nom:}") String nomExpediteur,
            @Value("${mail.smtp.hote:}") String hote,
            @Value("${mail.smtp.port:1025}") int port,
            @Value("${mail.smtp.utilisateur:}") String utilisateur,
            @Value("${mail.smtp.mot-de-passe:}") String motDePasse,
            ObjectMapper objectMapper
    ) {
        this(cle, adresseExpediteur, nomExpediteur, serveurSmtp(hote, port, utilisateur, motDePasse), objectMapper);
    }

    /** Sans SMTP : Brevo ou mode journal. */
    public EnvoiEmail(String cle, String adresseExpediteur, String nomExpediteur, ObjectMapper objectMapper) {
        this(cle, adresseExpediteur, nomExpediteur, (JavaMailSender) null, objectMapper);
    }

    EnvoiEmail(String cle, String adresseExpediteur, String nomExpediteur, JavaMailSender smtp, ObjectMapper objectMapper) {
        this.cle = nettoyer(cle);
        this.adresseExpediteur = nettoyer(adresseExpediteur);
        this.nomExpediteur = nettoyer(nomExpediteur).isEmpty() ? NOM_PAR_DEFAUT : nomExpediteur.strip();
        this.smtp = smtp;
        this.objectMapper = objectMapper;
    }

    /** Le serveur SMTP indiqué, ou null si aucun. */
    private static JavaMailSender serveurSmtp(String hote, int port, String utilisateur, String motDePasse) {
        if (nettoyer(hote).isEmpty()) {
            return null;
        }
        JavaMailSenderImpl serveur = new JavaMailSenderImpl();
        serveur.setHost(hote.strip());
        serveur.setPort(port);
        serveur.setDefaultEncoding("UTF-8");
        serveur.getJavaMailProperties().put("mail.smtp.connectiontimeout", "10000");
        serveur.getJavaMailProperties().put("mail.smtp.timeout", "20000");
        // Un vrai serveur demande un compte et une connexion chiffrée ; Mailpit, non.
        if (!nettoyer(utilisateur).isEmpty()) {
            serveur.setUsername(utilisateur.strip());
            serveur.setPassword(motDePasse);
            serveur.getJavaMailProperties().put("mail.smtp.auth", "true");
            serveur.getJavaMailProperties().put("mail.smtp.starttls.enable", "true");
        }
        return serveur;
    }

    private static String nettoyer(String valeur) {
        return valeur == null ? "" : valeur.strip();
    }

    private boolean brevo() {
        return !cle.isEmpty() && !adresseExpediteur.isEmpty();
    }

    /** « BREVO », « SMTP » ou « JOURNAL ». */
    public String canal() {
        if (brevo()) return "BREVO";
        return smtp != null ? "SMTP" : "JOURNAL";
    }

    /** Vrai si les e-mails partent réellement (Brevo ou SMTP). */
    public boolean reel() {
        return !"JOURNAL".equals(canal());
    }

    public String expediteur() {
        return reel() ? nomExpediteur + " <" + adresseEnvoi() + ">" : nomExpediteur;
    }

    private String adresseEnvoi() {
        return adresseExpediteur.isEmpty() ? ADRESSE_LOCALE : adresseExpediteur;
    }

    /** Envoie l'e-mail ; la référence du fournisseur, « SMTP » ou « JOURNAL ». Lève une exception si refusé. */
    public String envoyer(String adresse, String nom, String sujet, String texte) {
        switch (canal()) {
            case "BREVO":
                return parBrevo(adresse, nom, sujet, texte);
            case "SMTP":
                return parSmtp(adresse, nom, sujet, texte);
            default:
                LOG.info("[mode journal] E-mail non envoyé à {} : « {} »", adresse, sujet);
                return "JOURNAL";
        }
    }

    private String parSmtp(String adresse, String nom, String sujet, String texte) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(nomExpediteur + " <" + adresseEnvoi() + ">");
        message.setTo(nom == null || nom.isBlank() ? adresse : nom.strip() + " <" + adresse + ">");
        message.setSubject(sujet);
        message.setText(texte);
        try {
            smtp.send(message);
            return "SMTP";
        } catch (MailException refus) {
            throw new IllegalStateException("Le serveur d'envoi a refusé l'e-mail : " + refus.getMessage(), refus);
        }
    }

    private String parBrevo(String adresse, String nom, String sujet, String texte) {
        Map<String, Object> corps = Map.of(
                "sender", Map.of("name", nomExpediteur, "email", adresseExpediteur),
                "to", List.of(nom == null || nom.isBlank() ? Map.of("email", adresse) : Map.of("email", adresse, "name", nom)),
                "subject", sujet,
                "textContent", texte
        );
        try {
            HttpRequest requete = HttpRequest.newBuilder(BREVO)
                    .timeout(Duration.ofSeconds(20))
                    .header("api-key", cle)
                    .header("accept", "application/json")
                    .header("content-type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(corps)))
                    .build();
            HttpResponse<String> reponse = client.send(requete, HttpResponse.BodyHandlers.ofString());
            if (reponse.statusCode() / 100 != 2) {
                throw new IllegalStateException("Brevo a refusé l'envoi (" + reponse.statusCode() + ") : "
                        + raison(reponse.body()));
            }
            Object id = objectMapper.readValue(reponse.body(), Map.class).get("messageId");
            return id == null ? "BREVO" : id.toString();
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Envoi interrompu.", interruption);
        } catch (java.io.IOException reseau) {
            throw new IllegalStateException("Brevo est injoignable : " + reseau.getMessage(), reseau);
        }
    }

    private String raison(String corps) {
        try {
            Object message = objectMapper.readValue(corps, Map.class).get("message");
            return message == null ? corps : message.toString();
        } catch (RuntimeException illisible) {
            return corps;
        }
    }
}
