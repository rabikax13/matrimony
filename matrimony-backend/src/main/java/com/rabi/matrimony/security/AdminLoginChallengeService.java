package com.rabi.matrimony.security;

import com.rabi.matrimony.constants.AppConstants;
import com.rabi.matrimony.constants.AccountRole;
import com.rabi.matrimony.entity.AdminLoginChallengeEntity;
import com.rabi.matrimony.repository.AccountRepository;
import com.rabi.matrimony.repository.AdminLoginChallengeRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class AdminLoginChallengeService {

    public static final String COOKIE_NAME = AppConstants.ADMIN_CHALLENGE_COOKIE;
    private static final Duration LIFETIME = Duration.ofMinutes(5);
    private final SecureRandom random = new SecureRandom();
    private final AdminLoginChallengeRepository challenges;
    private final AccountRepository accounts;
    private final AuthCookies cookies;
    private final AdminTotp totp;

    AdminLoginChallengeService(AdminLoginChallengeRepository challenges, AccountRepository accounts,
                               AuthCookies cookies, AdminTotp totp) {
        this.challenges = challenges;
        this.accounts = accounts;
        this.cookies = cookies;
        this.totp = totp;
    }

    @Transactional
    public void start(UUID accountId, HttpServletResponse response) {
        byte[] data = new byte[32];
        random.nextBytes(data);
        String credential = Base64.getUrlEncoder().withoutPadding().encodeToString(data);
        challenges.save(new AdminLoginChallengeEntity(digest(credential), accountId, Instant.now().plus(LIFETIME)));
        cookies.put(response, COOKIE_NAME, credential, LIFETIME);
    }

    @Transactional
    public ChallengeResult verify(HttpServletRequest request, HttpServletResponse response, String code) {
        String hash = cookieHash(request);
        UUID accountId = hash == null ? null : challenges.owner(hash).orElse(null);
        if (accountId == null) {
            discardCookie(request, response);
            return new ChallengeResult(null, false);
        }

        var account = accounts.lockById(accountId).orElse(null);
        var challenge = challenges.lockByHash(hash).orElse(null);
        if (account == null || !account.active() || account.role() != AccountRole.ADMIN
                || challenge == null || !challenge.available(Instant.now())) {
            if (challenge != null) challenges.delete(challenge);
            discardCookie(request, response);
            return new ChallengeResult(null, false);
        }

        challenge.recordAttempt();
        if (totp.verify(accountId, code)) {
            challenges.delete(challenge);
            return new ChallengeResult(accountId, false);
        }
        if (challenge.available(Instant.now())) return new ChallengeResult(null, true);

        challenges.delete(challenge);
        discardCookie(request, response);
        return new ChallengeResult(null, false);
    }

    @Transactional
    public void clear(HttpServletRequest request, HttpServletResponse response) {
        String hash = cookieHash(request);
        if (hash != null) challenges.remove(hash);
        discardCookie(request, response);
    }

    private void discardCookie(HttpServletRequest request, HttpServletResponse response) {
        if (AuthSupport.findCookie(request, cookies.name(COOKIE_NAME)) != null) {
            cookies.clear(response, COOKIE_NAME);
        }
    }

    private String cookieHash(HttpServletRequest request) {
        String credential = AuthSupport.findCookie(request, cookies.name(COOKIE_NAME));
        return credential != null && credential.matches("[A-Za-z0-9_-]{43}") ? digest(credential) : null;
    }

    private String digest(String credential) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(credential.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    public record ChallengeResult(UUID accountId, boolean retryable) {}
}
