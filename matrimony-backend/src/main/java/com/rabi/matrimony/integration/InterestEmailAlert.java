package com.rabi.matrimony.integration;

import com.rabi.matrimony.security.EmailCryptoService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

@Component
public class InterestEmailAlert {

    private static final Logger log = LoggerFactory.getLogger(InterestEmailAlert.class);

    private final EmailCryptoService crypto;
    private final JavaMailSender mail;
    private final String sender;
    private final String inboxUrl;

    InterestEmailAlert(EmailCryptoService crypto, JavaMailSender mail,
                       @Value("${app.mail.from}") String sender,
                       @Value("${app.mail.frontend-url}") String frontendUrl) {
        this.crypto = crypto;
        this.mail = mail;
        this.sender = sender;
        this.inboxUrl = frontendUrl.strip().replaceFirst("/+$", "") + "/interests";
    }

    @TransactionalEventListener
    void sendAfterCommit(InterestCreated interest) {
        try {
            var message = new SimpleMailMessage();
            message.setFrom(sender);
            message.setTo(crypto.decrypt(interest.encryptedEmail()));
            message.setSubject("New interest on Matrimony");
            message.setText("A member sent you an interest. Sign in to view or respond to it.\n\n" + inboxUrl);
            mail.send(message);
        } catch (MailException | IllegalArgumentException failure) {
            log.warn("Interest email could not be sent for interest {} ({})",
                    interest.id(), failure.getClass().getSimpleName());
        }
    }

    public record InterestCreated(UUID id, String encryptedEmail) {}
}
