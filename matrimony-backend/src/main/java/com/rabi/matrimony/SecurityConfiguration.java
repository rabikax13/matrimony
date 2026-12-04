package com.rabi.matrimony;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

@Configuration
class SecurityConfiguration {

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityContextRepository sessions,
                                            JdbcClient jdbc, AccountSessionService accountSessions, JsonMapper json,
                                            TrustVerificationService trust) {
        var paths = PathPatternRequestMatcher.withDefaults();
        var signup = paths.matcher(POST, SignupController.SIGNUP_PATH);
        var resend = paths.matcher(POST, SignupController.RESEND_PATH);
        var signupVerify = paths.matcher(POST, SignupController.VERIFY_PATH);
        var login = paths.matcher(POST, LoginController.LOGIN_PATH);
        var loginVerify = paths.matcher(POST, LoginController.VERIFY_PATH);
        var csrfToken = paths.matcher(GET, LoginController.CSRF_PATH);

        var defaultDenied = new AccessDeniedHandlerImpl();

        return http
                .securityContext(context -> context.securityContextRepository(sessions))
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .addFilterAfter(new DeletedAccountSessionFilter(jdbc, accountSessions, json, trust.demoEnabled()), SecurityContextHolderFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(signup, resend, signupVerify, login, loginVerify, csrfToken,
                                paths.matcher(POST, LoginController.ADMIN_VERIFY_PATH)).permitAll()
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
                        .contentSecurityPolicy(policy -> policy.policyDirectives(
                                "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"))
                        .referrerPolicy(policy -> policy.policy(ReferrerPolicy.NO_REFERRER))
                        .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy",
                                "camera=(), microphone=(), geolocation=(), payment=()"))
                        .addHeaderWriter(new StaticHeadersWriter("Cross-Origin-Resource-Policy", "same-origin")))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler((request, response, failure) -> {
                            if (failure instanceof CsrfException) {
                                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                                json.writeValue(response.getOutputStream(), new ApiError("CSRF_FAILED",
                                        "Your security token is missing or expired. Try again.", Map.of()));
                            } else {
                                defaultDenied.handle(request, response, failure);
                            }
                        }))
                .logout(logout -> logout.logoutUrl(LoginController.LOGOUT_PATH)
                        .logoutSuccessHandler((request, response, authentication) -> response.setStatus(204)))
                .build();
    }
}
