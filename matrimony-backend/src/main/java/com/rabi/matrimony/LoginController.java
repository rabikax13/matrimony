package com.rabi.matrimony;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
class LoginController {

    static final String LOGIN_PATH = "/api/auth/login";
    static final String VERIFY_PATH = "/api/auth/login/verify-otp";
    static final String CSRF_PATH = "/api/auth/csrf";
    static final String LOGOUT_PATH = "/api/auth/logout";
    static final String SESSION_PATH = "/api/auth/session";
    static final String ADMIN_SESSION_PATH = "/api/admin/session";

    private final EmailOtpService otpService;
    private final SecurityContextRepository sessions;

    LoginController(EmailOtpService otpService, SecurityContextRepository sessions) {
        this.otpService = otpService;
        this.sessions = sessions;
    }

    @GetMapping(CSRF_PATH)
    Map<String, String> csrf(CsrfToken csrfToken) {
        return Map.of("headerName", csrfToken.getHeaderName(), "token", csrfToken.getToken());
    }

    @PostMapping(LOGIN_PATH)
    ResponseEntity<Void> login(@Valid @RequestBody EmailRequest request) {
        otpService.sendLogin(request.getEmail());
        return SignupController.codeRequestAccepted();
    }

    @PostMapping(VERIFY_PATH)
    ResponseEntity<ApiError> verify(@Valid @RequestBody VerifyEmailOtpRequest request,
                                    HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        var verified = otpService.verifyLogin(request.email(), request.code());
        if (verified.isEmpty()) {
            return SignupController.invalidOtp();
        }

        var oldSession = httpRequest.getSession(false);
        if (oldSession != null) {
            oldSession.invalidate();
        }

        var account = verified.get();
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                account.id().toString(), null, List.of(new SimpleGrantedAuthority("ROLE_" + account.role())));
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        sessions.saveContext(context, httpRequest, httpResponse);
        SecurityContextHolder.setContext(context);
        return ResponseEntity.noContent().build();
    }

    @GetMapping({SESSION_PATH, ADMIN_SESSION_PATH})
    Map<String, String> session(Authentication authentication) {
        return Map.of("accountId", authentication.getName(),
                "role", authentication.getAuthorities().iterator().next().getAuthority().substring("ROLE_".length()));
    }
}
