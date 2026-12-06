package com.rabi.matrimony.security;

import com.rabi.matrimony.constants.AppConstants;
import com.rabi.matrimony.controller.AccountErasureController;
import com.rabi.matrimony.controller.AccountExportController;
import com.rabi.matrimony.controller.TrustVerificationController;
import com.rabi.matrimony.dto.response.ApiError;
import com.rabi.matrimony.constants.AccountRole;
import com.rabi.matrimony.repository.AccountRepository;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.Map;

public final class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final AccountSessionService sessions;
    private final JsonMapper json;
    private final boolean demo;

    public JwtAuthenticationFilter(AccountSessionService sessions, JsonMapper json, boolean demo) {
        this.sessions = sessions;
        this.json = json;
        this.demo = demo;
    }

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var token = sessions.read(request).orElse(null);
        var account = token == null ? null : sessions.activeAccount(token).orElse(null);
        if (account != null) {
            if (phonePending(account, token.role()) && !allowsOnboarding(request)) {
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                response.setHeader("Cache-Control", "no-store");
                json.writeValue(response.getOutputStream(), new ApiError("PHONE_VERIFICATION_REQUIRED",
                        "Verify your phone number to continue.", Map.of()).withRequest(HttpStatus.FORBIDDEN, request));
                return;
            }

            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(AuthSupport.authentication(token.accountId(), token.role(), token));
            SecurityContextHolder.setContext(context);
        }
        chain.doFilter(request, response);
    }

    private boolean phonePending(AccountRepository.AccessState account, AccountRole role) {
        return role == AccountRole.MEMBER && account.getPhoneVerificationRequired()
                && (account.getPhoneVerifiedAt() == null || (!demo && "DEMO".equals(account.getPhoneVerificationMethod())));
    }

    private boolean allowsOnboarding(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.equals(AppConstants.AUTH_SESSION) || path.equals(AppConstants.AUTH_CSRF)
                || path.equals(AppConstants.AUTH_LOGOUT) || path.equals(AppConstants.AUTH_ADMIN_VERIFY)
                || path.equals(AppConstants.AUTH_LOGIN) || path.equals(AppConstants.AUTH_LOGIN_VERIFY)
                || path.equals(AppConstants.AUTH_SIGNUP) || path.equals(AppConstants.AUTH_SIGNUP_RESEND)
                || path.equals(AppConstants.AUTH_SIGNUP_VERIFY)
                || path.equals(AccountErasureController.PATH) || path.equals(AccountExportController.PATH)
                || path.equals(TrustVerificationController.PATH)
                || path.startsWith(TrustVerificationController.PATH + "/");
    }
}
