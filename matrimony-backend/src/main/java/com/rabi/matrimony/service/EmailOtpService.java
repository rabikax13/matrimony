package com.rabi.matrimony.service;

import com.rabi.matrimony.constants.OtpPurpose;
import com.rabi.matrimony.constants.AccountRole;
import com.rabi.matrimony.entity.AccountEntity;
import com.rabi.matrimony.entity.EmailOtpEntity;
import com.rabi.matrimony.repository.AccountPrivateRepository;
import com.rabi.matrimony.repository.AccountRepository;
import com.rabi.matrimony.repository.EmailOtpRepository;
import com.rabi.matrimony.security.EmailCryptoService;

import org.springframework.beans.factory.annotation.Value;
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
public class EmailOtpService {

    private static final int EXPIRY_MINUTES = 10;
    public static final int RESEND_SECONDS = 60;
    private static final int MAX_ATTEMPTS = 5;

    private final SecureRandom random = new SecureRandom();
    private final AccountRepository accounts;
    private final AccountPrivateRepository privateAccounts;
    private final EmailOtpRepository challenges;
    private final EmailCryptoService crypto;
    private final JavaMailSender mail;
    private final String sender;

    EmailOtpService(AccountRepository accounts, AccountPrivateRepository privateAccounts,
                     EmailOtpRepository challenges, EmailCryptoService crypto, JavaMailSender mail,
                     @Value("${app.mail.from}") String sender) {
        this.accounts = accounts;
        this.privateAccounts = privateAccounts;
        this.challenges = challenges;
        this.crypto = crypto;
        this.mail = mail;
        this.sender = sender;
    }

    @Transactional
    public void send(String email) {
        send(email, OtpPurpose.SIGNUP);
    }

    @Transactional
    public void sendLogin(String email) {
        send(email, OtpPurpose.LOGIN);
    }

    private void send(String email, OtpPurpose purpose) {
        findAccount(email, purpose).ifPresent(account -> {
            var now = OffsetDateTime.now(ZoneOffset.UTC);
            var stored = challenges.findById(account.id());
            var existing = stored.filter(challenge -> challenge.forPurpose(purpose.name()));
            if (existing.isPresent() && now.isBefore(existing.get().resendAfter())) {
                return;
            }

            String code;
            String digest;
            do {
                code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
                digest = hashCode(purpose, account.id(), code);
            } while (existing.isPresent() && existing.get().proof().equals(digest));

            var challenge = stored.orElseGet(() -> new EmailOtpEntity(account.id()));
            challenge.issue(purpose.name(), digest, now.plusMinutes(EXPIRY_MINUTES), now.plusSeconds(RESEND_SECONDS));
            challenges.save(challenge);

            var message = new SimpleMailMessage();
            message.setFrom(sender);
            var credentials = privateAccounts.findById(account.id()).orElseThrow();
            message.setTo(crypto.decrypt(credentials.emailEncrypted()));
            String label = purpose == OtpPurpose.SIGNUP ? "verification" : "login";
            message.setSubject("Your Matrimony " + label + " code");
            message.setText("Your Matrimony " + label + " code is " + code
                    + ". It expires in " + EXPIRY_MINUTES + " minutes. If you requested another code, use the most recent email.");
            mail.send(message);
        });
    }

    @Transactional
    public Optional<UUID> verifySignup(String email, String code) {
        return consume(email, code, OtpPurpose.SIGNUP).map(account -> {
            account.activate();
            return account.id();
        });
    }

    @Transactional
    public Optional<VerifiedAccount> verifyLogin(String email, String code) {
        return consume(email, code, OtpPurpose.LOGIN)
                .map(account -> new VerifiedAccount(account.id(), account.role().name()));
    }

    private Optional<AccountEntity> consume(String email, String code, OtpPurpose purpose) {
        var account = findAccount(email, purpose);
        if (account.isEmpty()) {
            return Optional.empty();
        }
        UUID id = account.get().id();
        var currentOtp = challenges.findById(id).filter(challenge -> challenge.forPurpose(purpose.name()));
        if (currentOtp.isEmpty()) {
            return Optional.empty();
        }

        var otp = currentOtp.get();
        if (!OffsetDateTime.now(ZoneOffset.UTC).isBefore(otp.expiresAt())
                || otp.failedAttempts() >= MAX_ATTEMPTS) {
            return Optional.empty();
        }

        String candidate = hashCode(purpose, id, code);
        if (!MessageDigest.isEqual(otp.proof().getBytes(StandardCharsets.US_ASCII),
                candidate.getBytes(StandardCharsets.US_ASCII))) {
            otp.recordFailure();
            return Optional.empty();
        }

        challenges.delete(otp);
        return account;
    }

    private String hashCode(OtpPurpose purpose, UUID id, String code) {
        return purpose == OtpPurpose.SIGNUP ? crypto.hashSignupCode(id, code) : crypto.hashLoginCode(id, code);
    }

    private Optional<AccountEntity> findAccount(String email, OtpPurpose purpose) {
        return accounts.lockByEmailHash(crypto.hashForLookup(email), purpose == OtpPurpose.SIGNUP ? "PENDING" : "ACTIVE")
                .filter(account -> purpose == OtpPurpose.LOGIN || account.role() == AccountRole.MEMBER);
    }

    public record VerifiedAccount(UUID id, String role) {
    }

}
