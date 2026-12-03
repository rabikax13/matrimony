package com.rabi.matrimony;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

final class DeletedAccountSessionFilter extends OncePerRequestFilter {

    private final JdbcClient jdbc;
    private final AccountSessionService sessions;

    DeletedAccountSessionFilter(JdbcClient jdbc, AccountSessionService sessions) {
        this.jdbc = jdbc;
        this.sessions = sessions;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        // The login flow stores the account UUID as the session principal.
        if (authentication != null && authentication.getPrincipal() instanceof String principal
                && !jdbc.sql("SELECT EXISTS (SELECT 1 FROM accounts WHERE id = :id)")
                        .param("id", UUID.fromString(principal)).query(Boolean.class).single()) {
            sessions.clear(request);
        }
        chain.doFilter(request, response);
    }
}
