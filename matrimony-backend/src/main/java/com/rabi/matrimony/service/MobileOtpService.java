package com.rabi.matrimony.service;

import com.rabi.matrimony.constants.OtpPurpose;
import com.rabi.matrimony.constants.AccountRole;
import com.rabi.matrimony.entity.AccountEntity;
import com.rabi.matrimony.entity.MobileOtpEntity;
import com.rabi.matrimony.exception.TrustFailure;
import com.rabi.matrimony.repository.AccountPrivateRepository;
import com.rabi.matrimony.repository.AccountRepository;
import com.rabi.matrimony.repository.MobileOtpRepository;
import com.rabi.matrimony.integration.VerificationProviders;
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
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class MobileOtpService {

    public static final String DEMO_INBOX = "mobile-auth@example.test";
    private static final int MAX_ATTEMPTS = 5;
    private static final Set<String> LOCAL_SMTP_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "mailpit");

    private final AccountRepository accounts;
    private final AccountPrivateRepository privateAccounts;
    private final MobileOtpRepository challenges;
    private final EmailCryptoService crypto;
    private final VerificationProviders providers;
    private final JavaMailSender mail;
    private final boolean demo;
    private final boolean localMail;
    private final String sender;
    private final SecureRandom random = new SecureRandom();

    public MobileOtpService(AccountRepository accounts, AccountPrivateRepository privateAccounts,
            MobileOtpRepository challenges, EmailCryptoService crypto, VerificationProviders providers, JavaMailSender mail, @Value("${app.trust.demo}") boolean demo,
            @Value("${spring.mail.host:}") String smtpHost, @Value("${app.mail.from}") String sender) {
        this.accounts = accounts;
        this.privateAccounts = privateAccounts;
        this.challenges = challenges;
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

    public boolean demo() {
        return demo;
    }

    public boolean localDemoMail() {
        return demo && localMail;
    }

    public void requireAvailable() {
        if (demo ? !localMail : !providers.smsAvailable()) {
            throw new TrustFailure(HttpStatus.SERVICE_UNAVAILABLE, "MOBILE_SIGNIN_UNAVAILABLE", demo
                    ? "Connect the app to local Mailpit to use demo mobile verification."
                    : "Mobile verification is unavailable. Please try again later.");
        }
    }

    @Transactional
    public void send(String mobile, OtpPurpose purpose) {
        requireAvailable();
        findAccount(mobile, purpose).ifPresent(account -> {
            var now = OffsetDateTime.now(ZoneOffset.UTC);
            var stored = challenges.findById(account.id());
            var existing = stored.filter(challenge -> challenge.forPurpose(purpose.name())).orElse(null);
            if (existing != null && now.isBefore(existing.resendAfter())) return;

            String proof = demo ? sendDemo(account.id(), mobile, purpose, existing) : providers.sendSms(mobile);
            boolean sameProviderChallenge = !demo && existing != null && proof.equals(existing.proof());
            var challenge = stored.orElseGet(() -> new MobileOtpEntity(account.id()));
            challenge.issue(purpose.name(), proof,
                    sameProviderChallenge ? existing.expiresAt() : now.plusMinutes(10),
                    now.plusSeconds(EmailOtpService.RESEND_SECONDS), sameProviderChallenge ? existing.failedAttempts() : 0);
            challenges.save(challenge);
        });
    }

    @Transactional
    public Optional<UUID> verifySignup(String mobile, String code) {
        return consume(mobile, code, OtpPurpose.SIGNUP).map(account -> {
            account.activate();
            account.verifyPhone(method(), OffsetDateTime.now(ZoneOffset.UTC));
            var credentials = privateAccounts.findById(account.id()).orElseThrow();
            credentials.setVerifiedPhoneEncrypted(credentials.loginMobileEncrypted());
            return account.id();
        });
    }

    @Transactional
    public Optional<EmailOtpService.VerifiedAccount> verifyLogin(String mobile, String code) {
        return consume(mobile, code, OtpPurpose.LOGIN)
                .map(account -> new EmailOtpService.VerifiedAccount(account.id(), account.role().name()));
    }

    private Optional<AccountEntity> consume(String mobile, String code, OtpPurpose purpose) {
        requireAvailable();
        var result = findAccount(mobile, purpose);
        if (result.isEmpty()) return Optional.empty();

        var account = result.get();
        var otp = challenges.findById(account.id()).filter(challenge -> challenge.forPurpose(purpose.name())).orElse(null);
        if (otp == null || !OffsetDateTime.now(ZoneOffset.UTC).isBefore(otp.expiresAt())
                || otp.failedAttempts() >= MAX_ATTEMPTS) return Optional.empty();

        boolean approved = demo
                ? MessageDigest.isEqual(otp.proof().getBytes(StandardCharsets.US_ASCII),
                        crypto.hashMobileCode(account.id(), purpose.name(), code).getBytes(StandardCharsets.US_ASCII))
                : providers.checkSms(otp.proof(), mobile, code);
        if (!approved) {
            otp.recordFailure();
            return Optional.empty();
        }

        challenges.delete(otp);
        return result;
    }

    private Optional<AccountEntity> findAccount(String mobile, OtpPurpose purpose) {
        return accounts.lockByMobileHash(crypto.hashMobileForLookup(mobile), method(),
                        purpose == OtpPurpose.SIGNUP ? "PENDING" : "ACTIVE")
                .filter(account -> (purpose == OtpPurpose.LOGIN && !demo) || account.role() == AccountRole.MEMBER);
    }

    private String sendDemo(UUID accountId, String mobile, OtpPurpose purpose, MobileOtpEntity previous) {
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

}
