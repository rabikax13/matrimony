package com.rabi.matrimony.service;

import com.rabi.matrimony.constants.InterestDirection;

import com.rabi.matrimony.constants.InterestDecision;

import com.rabi.matrimony.constants.InterestStatus;

import com.rabi.matrimony.security.EmailCryptoService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = "app.mail.frontend-url=https://matrimony.test/")
class InterestEmailIntegrationTest {

    @Autowired JdbcClient jdbc;
    @Autowired InterestService interests;
    @Autowired EmailCryptoService crypto;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean JavaMailSender mail;

    private final UUID senderAccount = UUID.randomUUID();
    private final UUID receiverAccount = UUID.randomUUID();
    private final UUID senderProfile = UUID.randomUUID();
    private final UUID receiverProfile = UUID.randomUUID();
    private final String receiverAddress = receiverAccount + "@example.test";

    @BeforeEach
    void createMembers() {
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            createMember(senderAccount, senderProfile, "Synthetic Sender");
            createMember(receiverAccount, receiverProfile, "Synthetic Recipient");
            jdbc.sql("""
                    INSERT INTO account_private (account_id, email_encrypted, email_hash)
                    VALUES (:id, :encrypted, :hash)
                    """).param("id", receiverAccount).param("encrypted", crypto.encrypt(receiverAddress))
                    .param("hash", crypto.hashForLookup(receiverAddress)).update();
        });
    }

    @AfterEach
    void removeMembers() {
        var ids = List.of(senderAccount, receiverAccount);
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            jdbc.sql("DELETE FROM account_private WHERE account_id IN (:ids)").param("ids", ids).update();
            jdbc.sql("DELETE FROM accounts WHERE id IN (:ids)").param("ids", ids).update();
        });
    }

    @Test
    void sendsOnePrivateAlertOnlyAfterTheInterestCommits() {
        var interest = new TransactionTemplate(transactions).execute(transaction -> {
            var request = asMember(senderAccount, () -> interests.send(receiverProfile));
            verifyNoInteractions(mail);
            return request;
        });
        assertNotNull(interest);
        assertEquals(InterestStatus.PENDING, interest.status());
        assertThrows(ProfileService.ProfileFailure.class, () -> asMember(senderAccount, () -> interests.send(receiverProfile)));
        assertThrows(ProfileService.ProfileFailure.class, () -> asMember(receiverAccount, () -> interests.send(senderProfile)));
        asMember(receiverAccount, () -> interests.respond(interest.id(), InterestDecision.ACCEPTED));

        var message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(message.capture());
        verifyNoMoreInteractions(mail);
        assertArrayEquals(new String[]{receiverAddress}, message.getValue().getTo());
        assertEquals("New interest on Matrimony", message.getValue().getSubject());
        assertTrue(message.getValue().getText().contains("https://matrimony.test/interests"));
        assertFalse(message.getValue().getText().contains("Synthetic Sender"));
    }

    @Test
    void sendsNoAlertForAnInterestThatRollsBack() {
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            asMember(senderAccount, () -> interests.send(receiverProfile));
            transaction.setRollbackOnly();
        });
        verifyNoInteractions(mail);
        assertNull(interests.between(senderProfile, receiverProfile));
    }

    @Test
    void mailFailureLeavesTheInterestVisible() {
        doThrow(new MailSendException("Test mail server unavailable")).when(mail).send(any(SimpleMailMessage.class));
        var interest = asMember(senderAccount, () -> interests.send(receiverProfile));
        var received = asMember(receiverAccount, () -> interests.list(InterestDirection.RECEIVED));
        assertEquals(1, received.size());
        assertEquals(interest.id(), received.getFirst().id());
        assertEquals(InterestStatus.PENDING, received.getFirst().status());
        verify(mail).send(any(SimpleMailMessage.class));
    }

    private <T> T asMember(UUID accountId, Supplier<T> action) {
        var before = SecurityContextHolder.getContext();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(accountId.toString(), null,
                List.of(new SimpleGrantedAuthority("ROLE_MEMBER"))));
        SecurityContextHolder.setContext(context);
        try {
            return action.get();
        } finally {
            SecurityContextHolder.setContext(before);
        }
    }

    private void createMember(UUID account, UUID profile, String name) {
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, 'MEMBER', 'ACTIVE')").param("id", account).update();
        jdbc.sql("""
                INSERT INTO profiles (id, account_id, full_name, gender, date_of_birth, marital_status,
                                      height_cm, city, education, occupation, approval_status)
                VALUES (:id, :account, :name, 'FEMALE', '1996-04-15', 'Never married',
                        165, 'Chennai', 'Bachelor''s', 'Engineer', 'APPROVED')
                """).param("id", profile).param("account", account).param("name", name).update();
    }
}
