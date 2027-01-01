package com.assistantrh.assistant_rh_api.service;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class EnvoiEmailTests {

    @Test
    void sansServeurCestLeModeJournal() {
        EnvoiEmail envoi = new EnvoiEmail("", "", null);

        assertEquals("JOURNAL", envoi.canal());
        assertEquals("JOURNAL", envoi.envoyer("hery@mef.gov.mg", "Hery", "S", "C"));
        assertEquals("SYGPERS – Service du Personnel", envoi.expediteur());
    }

    @Test
    void avecUnServeurSmtpLEmailPartVersLAdresseDeLAgent() {
        JavaMailSender serveur = mock(JavaMailSender.class);
        EnvoiEmail envoi = new EnvoiEmail("rh@mef.gov.mg", "", serveur);

        assertEquals("SMTP", envoi.canal());
        assertTrue(envoi.reel());
        assertEquals("SMTP", envoi.envoyer("hery@mef.gov.mg", "Hery RANDRIA", "Votre avancement", "Bonjour"));

        ArgumentCaptor<SimpleMailMessage> message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(serveur).send(message.capture());
        assertArrayEquals(new String[] {"Hery RANDRIA <hery@mef.gov.mg>"}, message.getValue().getTo());
        assertEquals("SYGPERS – Service du Personnel <rh@mef.gov.mg>", message.getValue().getFrom());
        assertEquals("Votre avancement", message.getValue().getSubject());
        assertEquals("Bonjour", message.getValue().getText());
    }

    @Test
    void unRefusDuServeurDevientUnEchecExplique() {
        JavaMailSender serveur = mock(JavaMailSender.class);
        doThrow(new MailSendException("connexion refusée")).when(serveur).send(any(SimpleMailMessage.class));
        EnvoiEmail envoi = new EnvoiEmail("rh@mef.gov.mg", "Service RH", serveur);

        IllegalStateException echec = assertThrows(IllegalStateException.class,
                () -> envoi.envoyer("hery@mef.gov.mg", null, "S", "C"));
        assertTrue(echec.getMessage().contains("connexion refusée"));
        assertEquals("Service RH <rh@mef.gov.mg>", envoi.expediteur());
    }

    @Test
    void sansAdresseDExpediteurCestCelleDuCompteSmtp() {
        EnvoiEmail envoi = new EnvoiEmail("", "", "smtp.exemple.mg", 587, "rh@exemple.mg", "secret");

        assertEquals("SMTP", envoi.canal());
        assertEquals("SYGPERS – Service du Personnel <rh@exemple.mg>", envoi.expediteur());
        assertEquals("JOURNAL", new EnvoiEmail("", "", " ", 587, "", "").canal());
    }
}
