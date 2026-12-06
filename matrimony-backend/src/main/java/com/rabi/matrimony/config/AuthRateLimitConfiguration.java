package com.rabi.matrimony.config;

import com.rabi.matrimony.controller.LoginController;
import com.rabi.matrimony.controller.SignupController;
import com.rabi.matrimony.controller.TrustVerificationController;
import com.rabi.matrimony.exception.RateLimitExceeded;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Configuration
class AuthRateLimitConfiguration implements WebMvcConfigurer {

    private final RateLimiter sendLimit;
    private final RateLimiter verifyLimit;

    AuthRateLimitConfiguration(
            @Value("${app.auth.rate-limit.send-per-minute:10}") int sends,
            @Value("${app.auth.rate-limit.verify-per-minute:30}") int verifications) {
        sendLimit = new RateLimiter(sends);
        verifyLimit = new RateLimiter(verifications);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(sendLimit).addPathPatterns(
                SignupController.SIGNUP_PATH, SignupController.RESEND_PATH, LoginController.LOGIN_PATH,
                TrustVerificationController.SEND_PHONE, TrustVerificationController.START_IDENTITY);
        registry.addInterceptor(verifyLimit).addPathPatterns(
                SignupController.VERIFY_PATH, LoginController.VERIFY_PATH, LoginController.ADMIN_VERIFY_PATH,
                TrustVerificationController.VERIFY_PHONE, TrustVerificationController.REFRESH_IDENTITY);
    }

    private static final class RateLimiter implements HandlerInterceptor {

        private static final long WINDOW_NANOS = TimeUnit.MINUTES.toNanos(1);
        private static final int MAX_CLIENTS_PER_WINDOW = 10_000;

        private final int maximum;
        private final Map<String, Integer> counts = new HashMap<>();
        private long windowStart = System.nanoTime();

        RateLimiter(int maximum) {
            if (maximum < 1) {
                throw new IllegalArgumentException("Authentication rate limits must be positive");
            }
            this.maximum = maximum;
        }

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
            if ("POST".equals(request.getMethod())) {
                consume(request.getRemoteAddr());
            }
            return true;
        }

        private synchronized void consume(String address) {
            long now = System.nanoTime();
            long elapsed = now - windowStart;
            if (elapsed >= WINDOW_NANOS) {
                counts.clear();
                windowStart = now;
                elapsed = 0;
            }

            Integer count = counts.get(address);
            if (count == null && counts.size() < MAX_CLIENTS_PER_WINDOW) {
                counts.put(address, 1);
            } else if (count != null && count < maximum) {
                counts.put(address, count + 1);
            } else {
                long retryAfter = TimeUnit.NANOSECONDS.toSeconds(WINDOW_NANOS - elapsed - 1) + 1;
                throw new RateLimitExceeded(retryAfter);
            }
        }
    }
}
