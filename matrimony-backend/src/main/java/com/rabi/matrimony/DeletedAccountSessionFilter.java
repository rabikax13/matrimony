package com.rabi.matrimony;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

final class DeletedAccountSessionFilter extends OncePerRequestFilter {

    private final JdbcClient jdbc;
    private final AccountSessionService sessions;
    private final JsonMapper json;
    private final boolean demo;

    DeletedAccountSessionFilter(JdbcClient jdbc, AccountSessionService sessions, JsonMapper json, boolean demo) {
        this.jdbc = jdbc;
        this.sessions = sessions;
        this.json = json;
        this.demo = demo;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        // The login flow stores the account UUID as the session principal.
        if (authentication != null && authentication.getPrincipal() instanceof String principal) {
            var phonePending = jdbc.sql("""
                    SELECT role = 'MEMBER' AND phone_verification_required AND
                          (phone_verified_at IS NULL OR (phone_verification_method = 'DEMO' AND NOT :demo))
                    FROM accounts WHERE id = :id
                    """).param("id", UUID.fromString(principal)).param("demo", demo).query(Boolean.class).optional();
            if (phonePending.isEmpty()) {
                sessions.clear(request);
            } else if (phonePending.get() && !allowsOnboarding(request)) {
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setHeader("Cache-Control", "no-store");
                json.writeValue(response.getOutputStream(), new ApiError("PHONE_VERIFICATION_REQUIRED",
                        "Verify your phone number to continue.", Map.of()));
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private boolean allowsOnboarding(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.equals(LoginController.SESSION_PATH) || path.equals(LoginController.CSRF_PATH)
                || path.equals(LoginController.LOGOUT_PATH) || path.equals(LoginController.ADMIN_VERIFY_PATH)
                || path.equals(LoginController.LOGIN_PATH) || path.equals(LoginController.VERIFY_PATH)
                || path.equals(SignupController.SIGNUP_PATH) || path.equals(SignupController.RESEND_PATH)
                || path.equals(SignupController.VERIFY_PATH)
                || path.equals(AccountErasureController.PATH) || path.equals(AccountExportController.PATH)
                || path.equals(TrustVerificationController.PATH)
                || path.startsWith(TrustVerificationController.PATH + "/");
    }
}
