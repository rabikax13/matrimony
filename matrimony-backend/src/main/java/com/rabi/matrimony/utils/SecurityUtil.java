package com.rabi.matrimony.utils;

import com.rabi.matrimony.constants.AccountRole;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.UUID;

public final class SecurityUtil {

    private SecurityUtil() {}

    public static Authentication getAuthentication() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

    public static UUID getCurrentAccountId() {
        try {
            return UUID.fromString(getCurrentUsername());
        } catch (IllegalArgumentException invalidPrincipal) {
            throw new AuthenticationCredentialsNotFoundException("Sign in to continue.", invalidPrincipal);
        }
    }

    public static String getCurrentUsername() {
        return requireAuthentication().getName();
    }

    public static AccountRole getCurrentRole() {
        var authentication = requireAuthentication();
        for (var role : AccountRole.values()) {
            if (hasRole(authentication, role)) {
                return role;
            }
        }
        throw new AuthenticationCredentialsNotFoundException("Sign in to continue.");
    }

    public static boolean isAdmin() {
        var authentication = getAuthentication();
        return isSignedIn(authentication) && hasRole(authentication, AccountRole.ADMIN);
    }

    private static Authentication requireAuthentication() {
        var authentication = getAuthentication();
        if (!isSignedIn(authentication)) {
            throw new AuthenticationCredentialsNotFoundException("Sign in to continue.");
        }
        return authentication;
    }

    private static boolean isSignedIn(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    private static boolean hasRole(Authentication authentication, AccountRole role) {
        return authentication.getAuthorities().stream().anyMatch(
                authority -> authority.getAuthority().equals("ROLE_" + role.name()));
    }
}
