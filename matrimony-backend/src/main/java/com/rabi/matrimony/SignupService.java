package com.rabi.matrimony;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
class SignupService {

    private final JdbcClient jdbc;
    private final EmailCryptoService emailCrypto;

    private final SignupOtpService otpService;

    SignupService(JdbcClient jdbc, EmailCryptoService emailCrypto, SignupOtpService otpService) {
        this.jdbc = jdbc;
        this.emailCrypto = emailCrypto;
        this.otpService = otpService;
    }

    @Transactional
    public void registerPendingMember(String email) {
        UUID accountId = UUID.randomUUID();
        String encryptedEmail = emailCrypto.encrypt(email);
        String emailHash = emailCrypto.hashForLookup(email);

        jdbc.sql("""
                INSERT INTO accounts (id, role, status)
                VALUES (:id, 'MEMBER', 'PENDING')
                """)
                .param("id", accountId)
                .update();

        int inserted = jdbc.sql("""
                INSERT INTO account_private (account_id, email_encrypted, email_hash)
                VALUES (:id, :encryptedEmail, :emailHash)
                ON CONFLICT (email_hash) DO NOTHING
                """)
                .param("id", accountId)
                .param("encryptedEmail", encryptedEmail)
                .param("emailHash", emailHash)
                .update();

        if (inserted == 0) {
            throw new EmailAlreadyRegisteredException();
        }
        otpService.send(email);
    }

    static class EmailAlreadyRegisteredException extends RuntimeException {
    }
}
