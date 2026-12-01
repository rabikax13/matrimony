package com.rabi.matrimony;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;

@Service
class SignupOtpService {

    private static final int EXPIRY_MINUTES = 10;
    private static final int RESEND_SECONDS = 60;
    private static final int MAX_ATTEMPTS = 5;

    private final SecureRandom random = new SecureRandom();
    private final JdbcClient jdbc;
    private final EmailCryptoService crypto;
    private final JavaMailSender mail;
    private final String sender;

    SignupOtpService(JdbcClient jdbc, EmailCryptoService crypto, JavaMailSender mail,
                     @Value("${app.mail.from}") String sender) {
        this.jdbc = jdbc;
        this.crypto = crypto;
        this.mail = mail;
        this.sender = sender;
    }

    @Transactional
    public void send(String email) {
        findPendingAccount(email).ifPresent(account -> {
            var now = OffsetDateTime.now(ZoneOffset.UTC);
            var existing = findOtp(account.id());
            if (existing.isPresent() && now.isBefore(existing.get().resendAfter())) {
                return;
            }

            String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
            jdbc.sql("""
                    INSERT INTO signup_otps (account_id, code_hash, expires_at, resend_after)
                    VALUES (:id, :hash, :expires, :resend)
                    ON CONFLICT (account_id) DO UPDATE
                    SET code_hash = EXCLUDED.code_hash, expires_at = EXCLUDED.expires_at,
                        resend_after = EXCLUDED.resend_after, failed_attempts = 0
                    """)
                    .param("id", account.id())
                    .param("hash", crypto.hashSignupCode(account.id(), code))
                    .param("expires", now.plusMinutes(EXPIRY_MINUTES))
                    .param("resend", now.plusSeconds(RESEND_SECONDS))
                    .update();

            var message = new SimpleMailMessage();
            message.setFrom(sender);
            message.setTo(crypto.decrypt(account.encryptedEmail()));
            message.setSubject("Your Matrimony verification code");
            message.setText("Your Matrimony verification code is " + code
                    + ". It expires in " + EXPIRY_MINUTES + " minutes.");
            mail.send(message);
        });
    }

    @Transactional
    public boolean verify(String email, String code) {
        var account = findPendingAccount(email);
        if (account.isEmpty()) {
            return false;
        }
        UUID id = account.get().id();
        var currentOtp = findOtp(id);
        if (currentOtp.isEmpty()) {
            return false;
        }
        var otp = currentOtp.get();
        if (!OffsetDateTime.now(ZoneOffset.UTC).isBefore(otp.expiresAt())
                || otp.failedAttempts() >= MAX_ATTEMPTS) {
            return false;
        }

        String candidate = crypto.hashSignupCode(id, code);
        if (!MessageDigest.isEqual(otp.hash().getBytes(StandardCharsets.US_ASCII),
                candidate.getBytes(StandardCharsets.US_ASCII))) {
            jdbc.sql("UPDATE signup_otps SET failed_attempts = failed_attempts + 1 WHERE account_id = :id")
                    .param("id", id).update();
            return false;
        }

        jdbc.sql("UPDATE accounts SET status = 'ACTIVE' WHERE id = :id")
                .param("id", id).update();
        jdbc.sql("DELETE FROM signup_otps WHERE account_id = :id")
                .param("id", id).update();
        return true;
    }

    private java.util.Optional<PendingAccount> findPendingAccount(String email) {
        return jdbc.sql("""
                SELECT a.id, p.email_encrypted
                FROM accounts a JOIN account_private p ON p.account_id = a.id
                WHERE p.email_hash = :hash AND a.status = 'PENDING'
                FOR UPDATE OF a
                """)
                .param("hash", crypto.hashForLookup(email))
                .query((rs, row) -> new PendingAccount(rs.getObject("id", UUID.class), rs.getString("email_encrypted")))
                .optional();
    }

    private java.util.Optional<Otp> findOtp(UUID id) {
        return jdbc.sql("""
                SELECT code_hash, expires_at, resend_after, failed_attempts
                FROM signup_otps WHERE account_id = :id
                """)
                .param("id", id)
                .query((rs, row) -> new Otp(rs.getString("code_hash"),
                        rs.getObject("expires_at", OffsetDateTime.class),
                        rs.getObject("resend_after", OffsetDateTime.class),
                        rs.getInt("failed_attempts")))
                .optional();
    }

    private record PendingAccount(UUID id, String encryptedEmail) {
    }

    private record Otp(String hash, OffsetDateTime expiresAt, OffsetDateTime resendAfter, int failedAttempts) {
    }
}
