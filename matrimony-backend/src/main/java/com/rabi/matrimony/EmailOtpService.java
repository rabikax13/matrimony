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
import java.util.Optional;
import java.util.UUID;

@Service
class EmailOtpService {

    private static final int EXPIRY_MINUTES = 10;
    static final int RESEND_SECONDS = 60;
    private static final int MAX_ATTEMPTS = 5;

    private final SecureRandom random = new SecureRandom();
    private final JdbcClient jdbc;
    private final EmailCryptoService crypto;
    private final JavaMailSender mail;
    private final String sender;

    EmailOtpService(JdbcClient jdbc, EmailCryptoService crypto, JavaMailSender mail,
                     @Value("${app.mail.from}") String sender) {
        this.jdbc = jdbc;
        this.crypto = crypto;
        this.mail = mail;
        this.sender = sender;
    }

    @Transactional
    public void send(String email) {
        send(email, Purpose.SIGNUP);
    }

    @Transactional
    public void sendLogin(String email) {
        send(email, Purpose.LOGIN);
    }

    private void send(String email, Purpose purpose) {
        findAccount(email, purpose).ifPresent(account -> {
            var now = OffsetDateTime.now(ZoneOffset.UTC);
            var existing = findOtp(account.id(), purpose);
            if (existing.isPresent() && now.isBefore(existing.get().resendAfter())) {
                return;
            }

            String code;
            String digest;
            do {
                code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
                digest = hashCode(purpose, account.id(), code);
            } while (existing.isPresent() && existing.get().hash().equals(digest));

            jdbc.sql("""
                    INSERT INTO email_otps (account_id, purpose, code_hash, expires_at, resend_after)
                    VALUES (:id, :purpose, :hash, :expires, :resend)
                    ON CONFLICT (account_id) DO UPDATE
                    SET purpose = EXCLUDED.purpose, code_hash = EXCLUDED.code_hash, expires_at = EXCLUDED.expires_at,
                        resend_after = EXCLUDED.resend_after, failed_attempts = 0
                    """)
                    .param("id", account.id())
                    .param("purpose", purpose.name())
                    .param("hash", digest)
                    .param("expires", now.plusMinutes(EXPIRY_MINUTES))
                    .param("resend", now.plusSeconds(RESEND_SECONDS))
                    .update();

            var message = new SimpleMailMessage();
            message.setFrom(sender);
            message.setTo(crypto.decrypt(account.encryptedEmail()));
            String label = purpose == Purpose.SIGNUP ? "verification" : "login";
            message.setSubject("Your Matrimony " + label + " code");
            message.setText("Your Matrimony " + label + " code is " + code
                    + ". It expires in " + EXPIRY_MINUTES + " minutes. If you requested another code, use the most recent email.");
            mail.send(message);
        });
    }

    @Transactional
    public Optional<UUID> verifySignup(String email, String code) {
        return consume(email, code, Purpose.SIGNUP).map(account -> {
            jdbc.sql("UPDATE accounts SET status = 'ACTIVE' WHERE id = :id")
                    .param("id", account.id()).update();
            return account.id();
        });
    }

    @Transactional
    public Optional<VerifiedAccount> verifyLogin(String email, String code) {
        return consume(email, code, Purpose.LOGIN)
                .map(account -> new VerifiedAccount(account.id(), account.role()));
    }

    private Optional<Account> consume(String email, String code, Purpose purpose) {
        var account = findAccount(email, purpose);
        if (account.isEmpty()) {
            return Optional.empty();
        }
        UUID id = account.get().id();
        var currentOtp = findOtp(id, purpose);
        if (currentOtp.isEmpty()) {
            return Optional.empty();
        }

        var otp = currentOtp.get();
        if (!OffsetDateTime.now(ZoneOffset.UTC).isBefore(otp.expiresAt())
                || otp.failedAttempts() >= MAX_ATTEMPTS) {
            return Optional.empty();
        }

        String candidate = hashCode(purpose, id, code);
        if (!MessageDigest.isEqual(otp.hash().getBytes(StandardCharsets.US_ASCII),
                candidate.getBytes(StandardCharsets.US_ASCII))) {
            jdbc.sql("UPDATE email_otps SET failed_attempts = failed_attempts + 1 WHERE account_id = :id")
                    .param("id", id).update();
            return Optional.empty();
        }

        jdbc.sql("DELETE FROM email_otps WHERE account_id = :id")
                .param("id", id).update();
        return account;
    }

    private String hashCode(Purpose purpose, UUID id, String code) {
        return purpose == Purpose.SIGNUP ? crypto.hashSignupCode(id, code) : crypto.hashLoginCode(id, code);
    }

    private Optional<Account> findAccount(String email, Purpose purpose) {
        return jdbc.sql("""
                SELECT a.id, a.role, p.email_encrypted
                FROM accounts a JOIN account_private p ON p.account_id = a.id
                WHERE p.email_hash = :hash AND a.status = :status
                FOR UPDATE OF a
                """)
                .param("hash", crypto.hashForLookup(email))
                .param("status", purpose == Purpose.SIGNUP ? "PENDING" : "ACTIVE")
                .query((rs, row) -> new Account(rs.getObject("id", UUID.class),
                        rs.getString("role"), rs.getString("email_encrypted")))
                .optional()
                .filter(account -> purpose == Purpose.LOGIN || "MEMBER".equals(account.role()));
    }

    private Optional<Otp> findOtp(UUID id, Purpose purpose) {
        return jdbc.sql("""
                SELECT code_hash, expires_at, resend_after, failed_attempts
                FROM email_otps WHERE account_id = :id AND purpose = :purpose
                """)
                .param("id", id)
                .param("purpose", purpose.name())
                .query((rs, row) -> new Otp(rs.getString("code_hash"),
                        rs.getObject("expires_at", OffsetDateTime.class),
                        rs.getObject("resend_after", OffsetDateTime.class),
                        rs.getInt("failed_attempts")))
                .optional();
    }

    private enum Purpose {
        SIGNUP, LOGIN
    }

    record VerifiedAccount(UUID id, String role) {
    }

    private record Account(UUID id, String role, String encryptedEmail) {
    }

    private record Otp(String hash, OffsetDateTime expiresAt, OffsetDateTime resendAfter, int failedAttempts) {
    }
}
