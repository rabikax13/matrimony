package com.rabi.matrimony;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.Map;

@RestController
class LoginController {

    static final String LOGIN_PATH = "/api/auth/login";
    static final String VERIFY_PATH = "/api/auth/login/verify-otp";
    static final String CSRF_PATH = "/api/auth/csrf";
    static final String ADMIN_VERIFY_PATH = "/api/auth/admin/verify-totp";
    private static final String PENDING_ADMIN = LoginController.class.getName() + ".pendingAdmin";

    static final String LOGOUT_PATH = "/api/auth/logout";
    static final String SESSION_PATH = "/api/auth/session";
    static final String ADMIN_SESSION_PATH = "/api/admin/session";

    private final EmailOtpService otpService;
    private final MobileOtpService mobileOtp;
    private final AccountSessionService sessions;

    private final AdminTotp adminTotp;
    private final AdminAudit audit;
    private final TrustVerificationService trust;

    LoginController(EmailOtpService otpService, MobileOtpService mobileOtp, AccountSessionService sessions,
                    AdminTotp adminTotp, AdminAudit audit,
                    TrustVerificationService trust) {
        this.otpService = otpService;
        this.mobileOtp = mobileOtp;
        this.sessions = sessions;
        this.adminTotp = adminTotp;
        this.audit = audit;
        this.trust = trust;
    }

    @GetMapping(CSRF_PATH)
    Map<String, String> csrf(CsrfToken csrfToken) {
        return Map.of("headerName", csrfToken.getHeaderName(), "token", csrfToken.getToken());
    }

    @PostMapping(LOGIN_PATH)
    ResponseEntity<Void> login(@Valid @RequestBody AuthContactRequest request) {
        if (request.getMobile() == null) {
            otpService.sendLogin(request.getEmail());
        } else {
            mobileOtp.send(request.getMobile(), MobileOtpService.Purpose.LOGIN);
        }
        return SignupController.codeRequestAccepted(request.getMobile() != null && mobileOtp.demo());
    }

    @PostMapping(VERIFY_PATH)
    ResponseEntity<?> verify(@Valid @RequestBody VerifyOtpRequest request,
                                    HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        var verified = request.getMobile() == null
                ? otpService.verifyLogin(request.getEmail(), request.getCode())
                : mobileOtp.verifyLogin(request.getMobile(), request.getCode());
        if (verified.isEmpty()) {
            return SignupController.invalidOtp();
        }

        var account = verified.get();
        if ("ADMIN".equals(account.role())) {
            sessions.clear(httpRequest);
            if (!adminTotp.configured(account.id())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ApiError("ADMIN_TOTP_NOT_CONFIGURED",
                        "Ask an operator to configure your authenticator.", Map.of()));
            }
            httpRequest.getSession().setAttribute(PENDING_ADMIN, new PendingAdmin(account.id()));
            return ResponseEntity.accepted().body(Map.of("next", "ADMIN_TOTP"));
        }
        sessions.open(account.id(), account.role(), httpRequest, httpResponse);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(ADMIN_VERIFY_PATH)
    ResponseEntity<ApiError> verifyAdministrator(@Valid @RequestBody AuthenticatorCode request,
                                                 HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        var session = httpRequest.getSession(false);
        if (session == null || !(session.getAttribute(PENDING_ADMIN) instanceof PendingAdmin pending)) {
            return expiredChallenge();
        }
        synchronized (pending) {
            if (pending.attempts >= 5 || !Instant.now().isBefore(pending.expiresAt)) {
                session.removeAttribute(PENDING_ADMIN);
                return expiredChallenge();
            }
            pending.attempts++;
            if (!adminTotp.verify(pending.accountId, request.code())) {
                if (pending.attempts == 5) {
                    session.removeAttribute(PENDING_ADMIN);
                    return expiredChallenge();
                }
                return ResponseEntity.badRequest().body(new ApiError("INVALID_AUTHENTICATOR_CODE",
                        "Enter the current code from your authenticator.", Map.of("code",
                        List.of("Enter the current code from your authenticator."))));
            }
            pending.attempts = 5;
            sessions.open(pending.accountId, "ADMIN", httpRequest, httpResponse);
            return ResponseEntity.noContent().build();
        }
    }

    private ResponseEntity<ApiError> expiredChallenge() {
        return ResponseEntity.badRequest().body(new ApiError("ADMIN_CHALLENGE_EXPIRED",
                "Request a new login code to try again.", Map.of()));
    }

    @GetMapping(ADMIN_SESSION_PATH)
    Map<String, Object> adminSession(Authentication authentication) {
        audit.requireAdmin(UUID.fromString(authentication.getName()));
        return session(authentication);
    }

    @GetMapping(SESSION_PATH)
    Map<String, Object> session(Authentication authentication) {
        UUID account = UUID.fromString(authentication.getName());
        return Map.of("accountId", authentication.getName(),
                "role", authentication.getAuthorities().iterator().next().getAuthority().substring("ROLE_".length()),
                "phoneVerificationRequired", trust.phonePending(account));
    }

    record AuthenticatorCode(@NotBlank @Pattern(regexp = "[0-9]{6}") String code) {}

    private static final class PendingAdmin {
        final UUID accountId;
        final Instant expiresAt = Instant.now().plusSeconds(300);
        int attempts;

        PendingAdmin(UUID accountId) {
            this.accountId = accountId;
        }
    }
}
