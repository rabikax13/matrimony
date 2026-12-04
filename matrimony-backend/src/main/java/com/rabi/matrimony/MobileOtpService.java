package com.rabi.matrimony;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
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
import java.util.Set;
import java.util.UUID;

@Service
class MobileOtpService {

    static final String DEMO_INBOX = "mobile-auth@example.test";
    private static final int MAX_ATTEMPTS = 5;
    private static final Set<String> LOCAL_SMTP_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "mailpit");

    private final JdbcClient jdbc;
    private final EmailCryptoService crypto;
    private final VerificationProviders providers;
    private final JavaMailSender mail;
    private final boolean demo;
    private final boolean localMail;
    private final String sender;
    private final SecureRandom random = new SecureRandom();

    MobileOtpService(JdbcClient jdbc, EmailCryptoService crypto, VerificationProviders providers,
            JavaMailSender mail, @Value("${app.trust.demo}") boolean demo,
            @Value("${spring.mail.host:}") String smtpHost, @Value("${app.mail.from}") String sender) {
        this.jdbc = jdbc;
        this.crypto = crypto;
        this.providers = providers;
        this.mail = mail;
        this.demo = demo;
        this.localMail = LOCAL_SMTP_HOSTS.contains(smtpHost.trim().toLowerCase(Locale.ROOT));
        this.sender = sender;
    }

    String method() {
        return demo ? "DEMO" : "TWILIO";
    }

    boolean demo() {
        return demo;
    }

    boolean localDemoMail() {
        return demo && localMail;
    }

    void requireAvailable() {
        if (demo ? !localMail : !providers.smsAvailable()) {
            throw new TrustFailure(HttpStatus.SERVICE_UNAVAILABLE, "MOBILE_SIGNIN_UNAVAILABLE", demo
                    ? "Connect the app to local Mailpit to use demo mobile verification."
                    : "Mobile verification is unavailable. Please try again later.");
        }
    }

    @Transactional
    public void send(String mobile, Purpose purpose) {
        requireAvailable();
        findAccount(mobile, purpose).ifPresent(account -> {
            var now = OffsetDateTime.now(ZoneOffset.UTC);
            var existing = challenge(account.id(), purpose);
            if (existing != null && now.isBefore(existing.resendAfter())) return;

            String proof = demo ? sendDemo(account.id(), mobile, purpose, existing) : providers.sendSms(mobile);
            boolean sameProviderChallenge = !demo && existing != null && proof.equals(existing.proof());
            jdbc.sql("""
                    INSERT INTO mobile_auth_challenges (account_id, purpose, proof, expires_at, resend_after, failed_attempts)
                    VALUES (:id, :purpose, :proof, :expires, :resend, :attempts)
                    ON CONFLICT (account_id) DO UPDATE SET purpose = EXCLUDED.purpose, proof = EXCLUDED.proof,
                       expires_at = EXCLUDED.expires_at, resend_after = EXCLUDED.resend_after,
                       failed_attempts = EXCLUDED.failed_attempts
                    """).param("id", account.id()).param("purpose", purpose.name()).param("proof", proof)
                    .param("expires", sameProviderChallenge ? existing.expiresAt() : now.plusMinutes(10))
                    .param("resend", now.plusSeconds(EmailOtpService.RESEND_SECONDS))
                    .param("attempts", sameProviderChallenge ? existing.failedAttempts() : 0).update();
        });
    }

    @Transactional
    public Optional<UUID> verifySignup(String mobile, String code) {
        return consume(mobile, code, Purpose.SIGNUP).map(account -> {
            jdbc.sql("""
                    UPDATE accounts SET status = 'ACTIVE', phone_verified_at = now(), phone_verification_method = :method
                    WHERE id = :id
                    """).param("id", account.id()).param("method", method()).update();
            jdbc.sql("""
                    UPDATE account_private SET verified_phone_encrypted = login_mobile_encrypted WHERE account_id = :id
                    """).param("id", account.id()).update();
            return account.id();
        });
    }

    @Transactional
    public Optional<EmailOtpService.VerifiedAccount> verifyLogin(String mobile, String code) {
        return consume(mobile, code, Purpose.LOGIN);
    }

    private Optional<EmailOtpService.VerifiedAccount> consume(String mobile, String code, Purpose purpose) {
        requireAvailable();
        var result = findAccount(mobile, purpose);
        if (result.isEmpty()) return Optional.empty();

        var account = result.get();
        var otp = challenge(account.id(), purpose);
        if (otp == null || !OffsetDateTime.now(ZoneOffset.UTC).isBefore(otp.expiresAt())
                || otp.failedAttempts() >= MAX_ATTEMPTS) return Optional.empty();

        boolean approved = demo
                ? MessageDigest.isEqual(otp.proof().getBytes(StandardCharsets.US_ASCII),
                        crypto.hashMobileCode(account.id(), purpose.name(), code).getBytes(StandardCharsets.US_ASCII))
                : providers.checkSms(otp.proof(), mobile, code);
        if (!approved) {
            jdbc.sql("""
                    UPDATE mobile_auth_challenges SET failed_attempts = failed_attempts + 1 WHERE account_id = :id
                    """).param("id", account.id()).update();
            return Optional.empty();
        }

        jdbc.sql("DELETE FROM mobile_auth_challenges WHERE account_id = :id").param("id", account.id()).update();
        return result;
    }

    private Optional<EmailOtpService.VerifiedAccount> findAccount(String mobile, Purpose purpose) {
        return jdbc.sql("""
                SELECT a.id, a.role FROM accounts a JOIN account_private p ON p.account_id = a.id
                WHERE p.login_mobile_hash = :hash AND p.login_mobile_method = :method AND a.status = :status
                FOR UPDATE OF a
                """).param("hash", crypto.hashMobileForLookup(mobile)).param("method", method())
                .param("status", purpose == Purpose.SIGNUP ? "PENDING" : "ACTIVE")
                .query(EmailOtpService.VerifiedAccount.class).optional()
                .filter(account -> (purpose == Purpose.LOGIN && !demo) || "MEMBER".equals(account.role()));
    }

    private Challenge challenge(UUID accountId, Purpose purpose) {
        return jdbc.sql("""
                SELECT proof, expires_at, resend_after, failed_attempts FROM mobile_auth_challenges
                WHERE account_id = :id AND purpose = :purpose
                """).param("id", accountId).param("purpose", purpose.name()).query(Challenge.class).optional().orElse(null);
    }

    private String sendDemo(UUID accountId, String mobile, Purpose purpose, Challenge previous) {
        String code;
        String proof;
        do {
            code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
            proof = crypto.hashMobileCode(accountId, purpose.name(), code);
        } while (previous != null && proof.equals(previous.proof()));

        var message = new SimpleMailMessage();
        message.setFrom(sender);
        message.setTo(DEMO_INBOX);
        message.setSubject("Your Matrimony demo mobile " + purpose.name().toLowerCase(Locale.ROOT) + " code");
        message.setText("Use " + code + " for the mobile number ending in "
                + mobile.substring(mobile.length() - 4)
                + ". It expires in 10 minutes. This demo sends no SMS.");
        mail.send(message);
        return proof;
    }

    enum Purpose { SIGNUP, LOGIN }

    private record Challenge(String proof, OffsetDateTime expiresAt, OffsetDateTime resendAfter, int failedAttempts) {}
}
