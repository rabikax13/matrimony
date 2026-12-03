package com.rabi.matrimony;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
class AccountSessionService {

    private final SecurityContextRepository sessions;

    AccountSessionService(SecurityContextRepository sessions) {
        this.sessions = sessions;
    }

    void clear(HttpServletRequest request) {
        var oldSession = request.getSession(false);
        if (oldSession != null) {
            oldSession.invalidate();
        }
        SecurityContextHolder.clearContext();
    }

    void open(UUID accountId, String role, HttpServletRequest request, HttpServletResponse response) {
        clear(request);
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                accountId.toString(), null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        sessions.saveContext(context, request, response);
        SecurityContextHolder.setContext(context);
    }
}
