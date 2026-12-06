package com.rabi.matrimony.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class AuthCookies {

    private final boolean secure;

    AuthCookies(@Value("${app.auth.cookie-secure:false}") boolean secure) {
        this.secure = secure;
    }

    public boolean secure() { return secure; }

    public String name(String baseName) {
        return secure ? "__Host-" + baseName : baseName;
    }

    void put(HttpServletResponse response, String baseName, String value, Duration maxAge) {
        var cookie = ResponseCookie.from(name(baseName), value).path("/").secure(secure)
                .httpOnly(true).sameSite("Lax").maxAge(maxAge).build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    void clear(HttpServletResponse response, String baseName) {
        put(response, baseName, "", Duration.ZERO);
    }
}
