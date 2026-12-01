package com.rabi.matrimony;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import static org.springframework.http.HttpMethod.POST;

@Configuration
class SecurityConfiguration {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) {
        var paths = PathPatternRequestMatcher.withDefaults();
        var signup = paths.matcher(POST, SignupController.SIGNUP_PATH);
        var resend = paths.matcher(POST, SignupController.RESEND_PATH);
        var verify = paths.matcher(POST, SignupController.VERIFY_PATH);

        return http
                .authorizeHttpRequests(auth -> auth.requestMatchers(signup, resend, verify).permitAll()
                        .anyRequest().authenticated())
                .csrf(csrf -> csrf.ignoringRequestMatchers(signup, resend, verify))
                .formLogin(Customizer.withDefaults())
                .httpBasic(Customizer.withDefaults())
                .build();
    }
}
