package com.rabi.matrimony.config;

import com.rabi.matrimony.constants.AppConstants;
import com.rabi.matrimony.controller.BillingController;
import com.rabi.matrimony.controller.ChatController;
import com.rabi.matrimony.controller.ContactNumberController;
import com.rabi.matrimony.controller.ContactSharingController;
import com.rabi.matrimony.controller.InterestController;
import com.rabi.matrimony.controller.MatchingController;
import com.rabi.matrimony.controller.MemberSafetyController;
import com.rabi.matrimony.controller.PhotoController;
import com.rabi.matrimony.controller.PreferencesController;
import com.rabi.matrimony.controller.ProfileController;
import com.rabi.matrimony.controller.ProfileSearchController;
import com.rabi.matrimony.controller.TrustVerificationController;
import com.rabi.matrimony.dto.response.ApiError;
import com.rabi.matrimony.security.AccountSessionService;
import com.rabi.matrimony.security.AuthCookies;
import com.rabi.matrimony.security.JwtAuthenticationFilter;
import com.rabi.matrimony.service.TrustVerificationService;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.HEAD;
import static org.springframework.http.HttpMethod.POST;

@Configuration
class SecurityConfig {

    private static final String API_CSP =
            "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
    private static final String DOCS_CSP =
            "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
                    + "img-src 'self' data:; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'";

    @Bean
    CsrfTokenRepository csrfTokenRepository(AuthCookies cookies) {
        var csrf = new CookieCsrfTokenRepository();
        csrf.setHeaderName(AppConstants.CSRF_HEADER);
        csrf.setCookieName(cookies.name(AppConstants.CSRF_COOKIE));
        csrf.setCookieCustomizer(cookie -> cookie.path("/").httpOnly(true).secure(cookies.secure()).sameSite("Lax"));
        return csrf;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, CsrfTokenRepository csrf,
                                            AccountSessionService accountSessions, JsonMapper json,
                                            TrustVerificationService trust,
                                            @Value("${springdoc.api-docs.enabled:false}") boolean docsEnabled) {
        var paths = PathPatternRequestMatcher.withDefaults();
        var signup = paths.matcher(POST, AppConstants.AUTH_SIGNUP);
        var resend = paths.matcher(POST, AppConstants.AUTH_SIGNUP_RESEND);
        var signupVerify = paths.matcher(POST, AppConstants.AUTH_SIGNUP_VERIFY);
        var login = paths.matcher(POST, AppConstants.AUTH_LOGIN);
        var loginVerify = paths.matcher(POST, AppConstants.AUTH_LOGIN_VERIFY);
        var csrfToken = paths.matcher(GET, AppConstants.AUTH_CSRF);
        var docsPaths = new OrRequestMatcher(paths.matcher("/api/docs"), paths.matcher("/api/docs/**"),
                paths.matcher("/api/openapi"), paths.matcher("/api/openapi.yaml"));
        RequestMatcher docsRead = request -> docsEnabled && docsPaths.matches(request)
                && (GET.matches(request.getMethod()) || HEAD.matches(request.getMethod()));

        return http
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .addFilterAfter(new JwtAuthenticationFilter(accountSessions, json, trust.demoEnabled()), SecurityContextHolderFilter.class)
                .csrf(config -> config.csrfTokenRepository(csrf))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(docsRead).permitAll()
                        .requestMatchers(docsPaths).denyAll()
                        .requestMatchers(signup, resend, signupVerify, login, loginVerify, csrfToken,
                                paths.matcher(POST, AppConstants.AUTH_ADMIN_VERIFY),
                                paths.matcher(POST, AppConstants.AUTH_LOGOUT)).permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers(BillingController.PATH, BillingController.PATH + "/**").hasRole("MEMBER")
                        .requestMatchers(MatchingController.PATH, MatchingController.PATH + "/**").hasRole("MEMBER")
                        .requestMatchers(TrustVerificationController.PATH,
                                TrustVerificationController.PATH + "/**").hasRole("MEMBER")
                        .requestMatchers(ProfileSearchController.PATH, ProfileSearchController.DETAIL_PATH,
                                InterestController.PATH, InterestController.PATH + "/**", ContactNumberController.PATH,
                                ContactSharingController.PATH, ContactSharingController.PATH + "/number", ContactSharingController.EMAIL_PATH).hasRole("MEMBER")
                        .requestMatchers(ChatController.PATH, ChatController.PATH + "/**",
                                MemberSafetyController.BLOCKS, MemberSafetyController.REPORTS).hasRole("MEMBER")
                        .requestMatchers(ProfileController.PROFILE_PATH, ProfileController.SUBMIT_PATH,
                                ProfileController.CONFIRM_REVIEW_PATH, PreferencesController.PATH, PhotoController.PATH).hasRole("MEMBER")
                        .anyRequest().hasAnyRole("MEMBER", "ADMIN"))
                .cors(cors -> cors.configurationSource(request -> new CorsConfiguration()))
                .headers(headers -> headers
                        .addHeaderWriter((request, response) -> response.setHeader(
                                "Content-Security-Policy", docsRead.matches(request) ? DOCS_CSP : API_CSP))
                        .referrerPolicy(policy -> policy.policy(ReferrerPolicy.NO_REFERRER))
                        .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy",
                                "camera=(), microphone=(), geolocation=(), payment=()"))
                        .addHeaderWriter(new StaticHeadersWriter("Cross-Origin-Resource-Policy", "same-origin")))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, failure) -> writeError(json, request, response,
                                HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "Sign in to continue."))
                        .accessDeniedHandler((request, response, failure) -> {
                            if (failure instanceof CsrfException) {
                                writeError(json, request, response, HttpStatus.FORBIDDEN, "CSRF_FAILED",
                                        "Your security token is missing or expired. Try again.");
                            } else {
                                writeError(json, request, response, HttpStatus.FORBIDDEN, "ACCESS_DENIED",
                                        "You do not have access to this resource.");
                            }
                        }))
                .logout(AbstractHttpConfigurer::disable)
                .build();
    }

    private void writeError(JsonMapper json, HttpServletRequest request, HttpServletResponse response,
                            HttpStatus status, String code, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader("Cache-Control", "no-store");
        json.writeValue(response.getOutputStream(), new ApiError(code, message, Map.of()).withRequest(status, request));
    }
}
