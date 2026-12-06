package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.dto.response.IdentityCheckResponse;
import com.rabi.matrimony.dto.response.VerificationStatus;
import com.rabi.matrimony.constants.AccountRole;
import com.rabi.matrimony.entity.AccountEntity;
import com.rabi.matrimony.entity.AccountPrivateEntity;
import com.rabi.matrimony.entity.IdentityVerificationEntity;
import com.rabi.matrimony.entity.PhoneVerificationChallengeEntity;
import com.rabi.matrimony.exception.RateLimitExceeded;
import com.rabi.matrimony.exception.TrustFailure;
import com.rabi.matrimony.integration.VerificationProviders;
import com.rabi.matrimony.repository.AccountPrivateRepository;
import com.rabi.matrimony.repository.AccountRepository;
import com.rabi.matrimony.repository.IdentityVerificationRepository;
import com.rabi.matrimony.repository.PhoneVerificationChallengeRepository;
import com.rabi.matrimony.security.EmailCryptoService;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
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
public class TrustVerificationService {

    static final String IDENTITY_CONSENT = "identity-v1";
    private static final int MAX_ATTEMPTS = 5;
    private final AccountRepository accounts;
    private final AccountPrivateRepository privateAccounts;
    private final PhoneVerificationChallengeRepository phoneChallenges;
    private final IdentityVerificationRepository identityChecks;
    private final EmailCryptoService crypto;
    private final VerificationProviders providers;
    private final JavaMailSender mail;
    private final boolean demo;
    private final MobileOtpService mobileOtp;
    private final String sender;
    private final SecureRandom random = new SecureRandom();

    TrustVerificationService(AccountRepository accounts, AccountPrivateRepository privateAccounts,
            PhoneVerificationChallengeRepository phoneChallenges, IdentityVerificationRepository identityChecks,
            EmailCryptoService crypto, VerificationProviders providers, JavaMailSender mail, MobileOtpService mobileOtp,
            @Value("${app.trust.demo}") boolean demo, @Value("${app.mail.from}") String sender) {
        this.accounts = accounts;
        this.privateAccounts = privateAccounts;
        this.phoneChallenges = phoneChallenges;
        this.identityChecks = identityChecks;
        this.crypto = crypto;
        this.providers = providers;
        this.mail = mail;
        this.demo = demo;
        this.mobileOtp = mobileOtp;
        this.sender = sender;
    }

    public boolean demoEnabled() {
        return demo;
    }

    public boolean phonePending(UUID accountId) {
        return accounts.findById(accountId).map(account -> account.phonePending(demo)).orElse(false);
    }

    @Transactional(readOnly = true)
    public VerificationStatus status() {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        var account = accounts.findById(accountId).orElseThrow(this::unavailable);
        var credentials = privateAccounts.findById(accountId).orElse(null);
        boolean verified = account.phoneVerified(demo);
        String encrypted = credentials == null ? null : credentials.verifiedPhoneEncrypted();
        String phone = verified && encrypted != null ? crypto.decrypt(encrypted) : null;
        String masked = phone == null ? null : "•••• " + phone.substring(phone.length() - 4);
        var latest = latestIdentityCheck(accountId);

        return new VerificationStatus(account.phoneVerificationRequired(), verified, masked, verified && account.demoPhone(),
                demo, demo ? mobileOtp.localDemoMail() : providers.smsAvailable(),
                demo || providers.identityAvailable(), latest == null ? "NOT_STARTED" : latest.status(),
                credentials != null && credentials.emailEncrypted() != null && account.active());
    }

    @Transactional
    public void sendPhoneCode(String phone) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        member(accountId);
        var now = now();
        var existing = phoneChallenges.findById(accountId).orElse(null);
        if (existing != null && now.isBefore(existing.resendAfter())) {
            throw new RateLimitExceeded(Math.max(1, Duration.between(now, existing.resendAfter()).toSeconds() + 1));
        }

        String method;
        String proof;
        if (demo) {
            mobileOtp.requireAvailable();
            if (!phone.matches("\\+91[6-9][0-9]{9}|\\+120255501[0-9]{2}")) {
                throw new TrustFailure(HttpStatus.BAD_REQUEST, "DEMO_PHONE_REQUIRED",
                        "Enter a valid 10-digit Indian mobile number.");
            }
            String recipient = demoEmail(accountId);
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
        var challenge = existing == null ? new PhoneVerificationChallengeEntity(accountId) : existing;
        challenge.issue(crypto.encrypt(phone), method, proof, now.plusMinutes(10), now.plusSeconds(60), attempts);
        phoneChallenges.save(challenge);
    }

    @Transactional
    public boolean verifyPhone(String code) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        var account = member(accountId);
        var challenge = phoneChallenges.findById(accountId).orElse(null);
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
            challenge.recordFailure();
            return false;
        }

        var credentials = privateAccounts.findById(accountId).orElseThrow(this::unavailable);
        account.verifyPhone(challenge.method(), now);
        credentials.setVerifiedPhoneEncrypted(challenge.phoneEncrypted());
        phoneChallenges.delete(challenge);
        return true;
    }

    @Transactional
    public IdentityCheckResponse startIdentity() {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        member(accountId);
        var prior = latestIdentityCheck(accountId);
        if (prior != null) {
            if (prior.status().equals("PENDING") || prior.status().equals("VERIFIED")
                    || (demo && prior.status().equals("DEMO_VERIFIED"))) {
                return refreshIdentity(prior);
            }
            if (now().isBefore(prior.consentedAt().plusMinutes(1))) {
                throw new RateLimitExceeded(60);
            }
        }
        UUID reference = UUID.randomUUID();
        var hosted = demo ? null : providers.startIdentity(reference);
        String status = demo ? "DEMO_VERIFIED" : "PENDING";
        identityChecks.save(new IdentityVerificationEntity(reference, accountId,
                hosted == null ? null : hosted.sessionId(), status, IDENTITY_CONSENT, now()));
        return new IdentityCheckResponse(status, hosted == null ? null : hosted.url());
    }

    @Transactional
    public IdentityCheckResponse refreshIdentity() {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        member(accountId);
        return refreshIdentity(latestIdentityCheck(accountId));
    }

    private IdentityCheckResponse refreshIdentity(IdentityVerificationEntity attempt) {
        if (attempt == null) return new IdentityCheckResponse("NOT_STARTED", null);
        if (!attempt.status().equals("PENDING")) return new IdentityCheckResponse(attempt.status(), null);
        var result = providers.identityDecision(attempt.providerSessionId(), attempt.id());
        if (!result.status().equals("PENDING")) {
            attempt.decide(result.status(), now());
        }
        return new IdentityCheckResponse(result.status(), result.url());
    }

    private IdentityVerificationEntity latestIdentityCheck(UUID accountId) {
        return identityChecks.findFirstByAccountIdOrderByConsentedAtDescIdDesc(accountId).orElse(null);
    }

    private AccountEntity member(UUID accountId) {
        var account = accounts.lockById(accountId).orElseThrow(this::unavailable);
        if (account.role() != AccountRole.MEMBER || !account.active()) {
            throw new TrustFailure(HttpStatus.FORBIDDEN, "VERIFICATION_UNAVAILABLE",
                    "Verification is available to active member accounts.");
        }
        return account;
    }

    private TrustFailure unavailable() {
        return new TrustFailure(HttpStatus.NOT_FOUND, "ACCOUNT_UNAVAILABLE", "This account is unavailable.");
    }

    private String demoEmail(UUID accountId) {
        String address = privateAccounts.findById(accountId).map(AccountPrivateEntity::emailEncrypted)
                .map(crypto::decrypt).orElse("");
        return address.endsWith("@example.test") ? address : MobileOtpService.DEMO_INBOX;
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

}
