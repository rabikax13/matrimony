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
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;

@Service
class TrustVerificationService {

    static final String IDENTITY_CONSENT = "identity-v1";
    private static final int MAX_ATTEMPTS = 5;
    private static final String ACCOUNT_FIELDS = """
            SELECT a.role, a.status, a.phone_verification_required, a.phone_verified_at,
                   a.phone_verification_method, p.verified_phone_encrypted, p.email_encrypted
            FROM accounts a LEFT JOIN account_private p ON p.account_id = a.id
            WHERE a.id = :account
            """;

    private final JdbcClient jdbc;
    private final EmailCryptoService crypto;
    private final VerificationProviders providers;
    private final JavaMailSender mail;
    private final boolean demo;
    private final MobileOtpService mobileOtp;
    private final String sender;
    private final SecureRandom random = new SecureRandom();

    TrustVerificationService(JdbcClient jdbc, EmailCryptoService crypto, VerificationProviders providers,
            JavaMailSender mail, MobileOtpService mobileOtp, @Value("${app.trust.demo}") boolean demo, @Value("${app.mail.from}") String sender) {
        this.jdbc = jdbc;
        this.crypto = crypto;
        this.providers = providers;
        this.mail = mail;
        this.demo = demo;
        this.mobileOtp = mobileOtp;
        this.sender = sender;
    }

    boolean demoEnabled() {
        return demo;
    }

    boolean phonePending(UUID accountId) {
        return jdbc.sql("""
                SELECT role = 'MEMBER' AND phone_verification_required AND
                       (phone_verified_at IS NULL OR (phone_verification_method = 'DEMO' AND NOT :demo))
                FROM accounts WHERE id = :account
                """).param("account", accountId).param("demo", demo).query(Boolean.class).optional().orElse(false);
    }

    Status status(UUID accountId) {
        var account = account(accountId, false);
        boolean verified = account.phoneVerifiedAt() != null && (demo || !"DEMO".equals(account.phoneVerificationMethod()));
        String phone = verified && account.verifiedPhoneEncrypted() != null
                ? crypto.decrypt(account.verifiedPhoneEncrypted()) : null;
        String masked = phone == null ? null : "•••• " + phone.substring(phone.length() - 4);
        return new Status(account.phoneVerificationRequired(), verified, masked,
                verified && "DEMO".equals(account.phoneVerificationMethod()),
                demo, demo ? mobileOtp.localDemoMail() : providers.smsAvailable(),
                demo || providers.identityAvailable(), identity(accountId).status(),
                account.emailEncrypted() != null && "ACTIVE".equals(account.status()));
    }

    @Transactional
    public void sendPhoneCode(UUID accountId, String phone) {
        var account = member(accountId);
        var now = now();
        var existing = challenge(accountId);
        if (existing != null && now.isBefore(existing.resendAt())) {
            throw new RateLimitExceeded(Math.max(1, Duration.between(now, existing.resendAt()).toSeconds() + 1));
        }

        String method;
        String proof;
        if (demo) {
            mobileOtp.requireAvailable();
            if (!phone.matches("\\+91[6-9][0-9]{9}|\\+120255501[0-9]{2}")) {
                throw new TrustFailure(HttpStatus.BAD_REQUEST, "DEMO_PHONE_REQUIRED",
                        "Enter a valid 10-digit Indian mobile number.");
            }
            String recipient = demoEmail(account);
            method = "DEMO";
            String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
            proof = crypto.hashPhoneCode(accountId, phone, code);
            var message = new SimpleMailMessage();
            message.setFrom(sender);
            message.setTo(recipient);
            message.setSubject("Matrimony demo phone verification code");
            message.setText("Your demo phone verification code is " + code + ". It expires in 10 minutes.");
            mail.send(message);
        } else {
            method = "TWILIO";
            proof = providers.sendSms(phone);
        }
        int attempts = existing != null && proof.equals(existing.proof()) ? existing.failedAttempts() : 0;
        jdbc.sql("""
                INSERT INTO phone_verification_challenges (account_id, phone_encrypted, method, proof,
                    expires_at, resend_at, failed_attempts)
                VALUES (:account, :phone, :method, :proof, :expires, :resend, :attempts)
                ON CONFLICT (account_id) DO UPDATE SET phone_encrypted = EXCLUDED.phone_encrypted,
                    method = EXCLUDED.method, proof = EXCLUDED.proof, expires_at = EXCLUDED.expires_at,
                    resend_at = EXCLUDED.resend_at, failed_attempts = EXCLUDED.failed_attempts
                """).param("account", accountId).param("phone", crypto.encrypt(phone)).param("method", method)
                .param("proof", proof).param("expires", now.plusMinutes(10)).param("resend", now.plusSeconds(60))
                .param("attempts", attempts).update();
    }

    @Transactional
    public boolean verifyPhone(UUID accountId, String code) {
        member(accountId);
        var challenge = challenge(accountId);
        var now = now();
        if (challenge == null || !now.isBefore(challenge.expiresAt()) || challenge.failedAttempts() >= MAX_ATTEMPTS
                || demo != challenge.method().equals("DEMO")) {
            return false;
        }
        String phone = crypto.decrypt(challenge.phoneEncrypted());
        boolean approved = demo ? MessageDigest.isEqual(challenge.proof().getBytes(StandardCharsets.US_ASCII),
                crypto.hashPhoneCode(accountId, phone, code).getBytes(StandardCharsets.US_ASCII))
                : providers.checkSms(challenge.proof(), phone, code);
        if (!approved) {
            jdbc.sql("""
                    UPDATE phone_verification_challenges SET failed_attempts = failed_attempts + 1
                    WHERE account_id = :account
                    """).param("account", accountId).update();
            return false;
        }

        jdbc.sql("""
                UPDATE accounts SET phone_verified_at = :now, phone_verification_method = :method
                WHERE id = :account
                """).param("account", accountId).param("now", now).param("method", challenge.method()).update();
        jdbc.sql("UPDATE account_private SET verified_phone_encrypted = :phone WHERE account_id = :account")
                .param("account", accountId).param("phone", challenge.phoneEncrypted()).update();
        jdbc.sql("DELETE FROM phone_verification_challenges WHERE account_id = :account")
                .param("account", accountId).update();
        return true;
    }

    @Transactional
    public IdentityView startIdentity(UUID accountId) {
        member(accountId);
        var prior = identity(accountId);
        if (prior.status().equals("PENDING") || prior.status().equals("VERIFIED")
                || (demo && prior.status().equals("DEMO_VERIFIED"))) {
            return refreshIdentity(prior);
        }
        if (prior.consentedAt() != null && now().isBefore(prior.consentedAt().plusMinutes(1))) {
            throw new RateLimitExceeded(60);
        }
        UUID reference = UUID.randomUUID();
        var hosted = demo ? null : providers.startIdentity(reference);
        String status = demo ? "DEMO_VERIFIED" : "PENDING";
        jdbc.sql("""
                INSERT INTO identity_verifications (id, account_id, provider_session_id, status, consent_version, decided_at)
                VALUES (:id, :account, :session, :status, :consent, CASE WHEN :status = 'PENDING' THEN NULL ELSE now() END)
                """).param("id", reference).param("account", accountId)
                .param("session", hosted == null ? null : hosted.sessionId())
                .param("status", status).param("consent", IDENTITY_CONSENT).update();
        return new IdentityView(status, hosted == null ? null : hosted.url());
    }

    @Transactional
    public IdentityView refreshIdentity(UUID accountId) {
        member(accountId);
        return refreshIdentity(identity(accountId));
    }

    private IdentityView refreshIdentity(IdentityAttempt attempt) {
        if (!attempt.status().equals("PENDING")) return new IdentityView(attempt.status(), null);
        var result = providers.identityDecision(attempt.providerSessionId(), attempt.id());
        if (!result.status().equals("PENDING")) {
            jdbc.sql("UPDATE identity_verifications SET status = :status, decided_at = now() WHERE id = :id")
                    .param("status", result.status()).param("id", attempt.id()).update();
        }
        return new IdentityView(result.status(), result.url());
    }

    private IdentityAttempt identity(UUID accountId) {
        return jdbc.sql("""
                SELECT id, provider_session_id, status, consented_at FROM identity_verifications
                WHERE account_id = :account ORDER BY consented_at DESC, id DESC LIMIT 1
                """).param("account", accountId).query(IdentityAttempt.class).optional()
                .orElse(new IdentityAttempt(null, null, "NOT_STARTED", null));
    }

    private Account member(UUID accountId) {
        var account = account(accountId, true);
        if (!"MEMBER".equals(account.role()) || !"ACTIVE".equals(account.status())) {
            throw new TrustFailure(HttpStatus.FORBIDDEN, "VERIFICATION_UNAVAILABLE",
                    "Verification is available to active member accounts.");
        }
        return account;
    }

    private Account account(UUID accountId, boolean lock) {
        return jdbc.sql(ACCOUNT_FIELDS + (lock ? " FOR UPDATE OF a" : "")).param("account", accountId)
                .query(Account.class).optional().orElseThrow(() -> new TrustFailure(HttpStatus.NOT_FOUND,
                        "ACCOUNT_UNAVAILABLE", "This account is unavailable."));
    }

    private Challenge challenge(UUID accountId) {
        return jdbc.sql("""
                SELECT phone_encrypted, method, proof, expires_at, resend_at, failed_attempts
                FROM phone_verification_challenges WHERE account_id = :account
                """).param("account", accountId).query(Challenge.class).optional().orElse(null);
    }

    private String demoEmail(Account account) {
        String address = account.emailEncrypted() == null ? "" : crypto.decrypt(account.emailEncrypted());
        return address.endsWith("@example.test") ? address : MobileOtpService.DEMO_INBOX;
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    record Status(boolean phoneRequired, boolean phoneVerified, String maskedPhone, boolean demoPhone,
                  boolean demo, boolean smsAvailable, boolean identityAvailable, String identityStatus,
                  boolean emailVerified) {}
    record IdentityView(String status, String url) {}
    private record Account(String role, String status, boolean phoneVerificationRequired, OffsetDateTime phoneVerifiedAt,
                           String phoneVerificationMethod, String verifiedPhoneEncrypted, String emailEncrypted) {}
    private record Challenge(String phoneEncrypted, String method, String proof, OffsetDateTime expiresAt,
                             OffsetDateTime resendAt, int failedAttempts) {}
    private record IdentityAttempt(UUID id, UUID providerSessionId, String status, OffsetDateTime consentedAt) {}
}
