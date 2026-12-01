package com.rabi.matrimony;

import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

@Configuration
class SecurityConfiguration {

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityContextRepository sessions) {
        var paths = PathPatternRequestMatcher.withDefaults();
        var signup = paths.matcher(POST, SignupController.SIGNUP_PATH);
        var resend = paths.matcher(POST, SignupController.RESEND_PATH);
        var signupVerify = paths.matcher(POST, SignupController.VERIFY_PATH);
        var login = paths.matcher(POST, LoginController.LOGIN_PATH);
        var loginVerify = paths.matcher(POST, LoginController.VERIFY_PATH);
        var csrfToken = paths.matcher(GET, LoginController.CSRF_PATH);

        return http
                .securityContext(context -> context.securityContextRepository(sessions))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(signup, resend, signupVerify, login, loginVerify, csrfToken).permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().hasAnyRole("MEMBER", "ADMIN"))
                .csrf(csrf -> csrf.ignoringRequestMatchers(signup, resend, signupVerify))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .logout(logout -> logout.logoutUrl(LoginController.LOGOUT_PATH)
                        .logoutSuccessHandler((request, response, authentication) -> response.setStatus(204)))
                .build();
    }
}
