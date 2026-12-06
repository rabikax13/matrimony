package com.rabi.matrimony.security;

import com.rabi.matrimony.constants.AppConstants;
import com.rabi.matrimony.constants.AccountRole;
import com.rabi.matrimony.dto.response.AccountSessionResponse;
import com.rabi.matrimony.repository.AccountRepository;
import com.rabi.matrimony.repository.AdminLoginChallengeRepository;
import com.rabi.matrimony.repository.AuthTokenRevocationRepository;
import com.rabi.matrimony.service.AdminAudit;
import com.rabi.matrimony.utils.SecurityUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class AccountSessionService {

    public static final String COOKIE_NAME = AppConstants.ACCESS_COOKIE;
    private final JwtTokenService tokens;
    private final AuthCookies cookies;
    private final AdminLoginChallengeService adminLogin;
    private final CsrfTokenRepository csrf;
    private final AccountRepository accounts;
    private final AuthTokenRevocationRepository revocations;
    private final AdminLoginChallengeRepository challenges;
    private final ApplicationEventPublisher events;
    private final AdminAudit adminAudit;
    private final boolean demo;

    AccountSessionService(JwtTokenService tokens, AuthCookies cookies, AdminLoginChallengeService adminLogin,
                          CsrfTokenRepository csrf, AccountRepository accounts,
                          AuthTokenRevocationRepository revocations, AdminLoginChallengeRepository challenges,
                          ApplicationEventPublisher events, AdminAudit adminAudit,
                          @Value("${app.trust.demo:false}") boolean demo) {
        this.tokens = tokens;
        this.cookies = cookies;
        this.adminLogin = adminLogin;
        this.csrf = csrf;
        this.accounts = accounts;
        this.revocations = revocations;
        this.challenges = challenges;
        this.events = events;
        this.adminAudit = adminAudit;
        this.demo = demo;
    }

    public AccountSessionResponse current() {
        return viewOf(SecurityUtil.getCurrentAccountId());
    }

    public AccountSessionResponse currentAdmin() {
        var accountId = SecurityUtil.getCurrentAccountId();
        adminAudit.requireAdmin(accountId);
        return viewOf(accountId);
    }

    private AccountSessionResponse viewOf(UUID accountId) {
        boolean phonePending = accounts.findById(accountId).map(account -> account.phonePending(demo)).orElse(false);
        return new AccountSessionResponse(accountId, SecurityUtil.getCurrentRole(), phonePending);
    }

    @Transactional
    public void clear(HttpServletRequest request, HttpServletResponse response) {
        end(request, response);
        cookies.clear(response, COOKIE_NAME);
    }

    @Transactional
    public void open(UUID accountId, AccountRole role, HttpServletRequest request, HttpServletResponse response) {
        end(request, response);
        cookies.put(response, COOKIE_NAME, tokens.issue(accountId, role), tokens.lifetime());
    }

    private void end(HttpServletRequest request, HttpServletResponse response) {
        read(request).ifPresent(token -> {
            revocations.revoke(token.id(), token.expiresAt());
            events.publishEvent(new Revoked(token.id()));
        });
        adminLogin.clear(request, response);
        csrf.saveToken(null, request, response);
        SecurityContextHolder.clearContext();
    }

    Optional<JwtTokenService.Token> read(HttpServletRequest request) {
        return tokens.read(AuthSupport.findCookie(request, cookies.name(COOKIE_NAME)));
    }

    Optional<AccountRepository.AccessState> activeAccount(JwtTokenService.Token token) {
        if (!Instant.now().isBefore(token.expiresAt())) return Optional.empty();
        return accounts.activeAccess(token.accountId(), token.role(), token.id());
    }

    public boolean isCurrent(JwtTokenService.Token token) {
        return activeAccount(token).isPresent();
    }

    public record Revoked(UUID tokenId) {}

    @Scheduled(fixedDelay = 300_000)
    @Transactional
    public void deleteExpiredAuthState() {
        Instant now = Instant.now();
        revocations.deleteExpired(now);
        challenges.deleteExpired(now);
    }
}
