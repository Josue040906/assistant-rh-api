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

/**
 * L'expédition d'un e-mail par SMTP : Gmail (smtp.gmail.com, port 587, avec un mot
 * de passe d'application), ou plus tard le serveur du ministère. Sans serveur
 * indiqué, mode « journal » : rien ne part, l'envoi est seulement noté.
 *
 * Configuration (.env) : MAIL_SMTP_HOTE, MAIL_SMTP_PORT, MAIL_SMTP_UTILISATEUR,
 * MAIL_SMTP_MOT_DE_PASSE, MAIL_EXPEDITEUR_ADRESSE, MAIL_EXPEDITEUR_NOM.
 */
@Component
public class EnvoiEmail {

    private static final Logger LOG = LoggerFactory.getLogger(EnvoiEmail.class);
    private static final String NOM_PAR_DEFAUT = "SYGPERS – Service du Personnel";
    // Adresse d'expéditeur quand aucune n'est indiquée : celle du compte SMTP, sinon celle-ci.
    private static final String ADRESSE_LOCALE = "sygpers@localhost";

    private final String adresseExpediteur;
    private final String nomExpediteur;
    private final JavaMailSender smtp;

    @Autowired
    public EnvoiEmail(
            @Value("${mail.expediteur.adresse:}") String adresseExpediteur,
            @Value("${mail.expediteur.nom:}") String nomExpediteur,
            @Value("${mail.smtp.hote:}") String hote,
            @Value("${mail.smtp.port:587}") int port,
            @Value("${mail.smtp.utilisateur:}") String utilisateur,
            @Value("${mail.smtp.mot-de-passe:}") String motDePasse
    ) {
        this(nettoyer(adresseExpediteur).isEmpty() ? nettoyer(utilisateur) : adresseExpediteur,
                nomExpediteur, serveurSmtp(hote, port, utilisateur, motDePasse));
    }

    EnvoiEmail(String adresseExpediteur, String nomExpediteur, JavaMailSender smtp) {
        this.adresseExpediteur = nettoyer(adresseExpediteur);
        this.nomExpediteur = nettoyer(nomExpediteur).isEmpty() ? NOM_PAR_DEFAUT : nomExpediteur.strip();
        this.smtp = smtp;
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
        // Avec un compte : identification et connexion chiffrée (Gmail les exige).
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

    /** « SMTP » ou « JOURNAL ». */
    public String canal() {
        return smtp != null ? "SMTP" : "JOURNAL";
    }

    /** Vrai si les e-mails partent réellement. */
    public boolean reel() {
        return smtp != null;
    }

    public String expediteur() {
        return reel() ? nomExpediteur + " <" + adresseEnvoi() + ">" : nomExpediteur;
    }

    private String adresseEnvoi() {
        return adresseExpediteur.isEmpty() ? ADRESSE_LOCALE : adresseExpediteur;
    }

    /** Envoie l'e-mail ; « SMTP », ou « JOURNAL » en mode journal. Lève une exception si refusé. */
    public String envoyer(String adresse, String nom, String sujet, String texte) {
        if (!reel()) {
            LOG.info("[mode journal] E-mail non envoyé à {} : « {} »", adresse, sujet);
            return "JOURNAL";
        }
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
}
