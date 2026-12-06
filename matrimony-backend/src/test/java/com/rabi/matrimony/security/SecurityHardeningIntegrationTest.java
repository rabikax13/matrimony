package com.rabi.matrimony.security;

import com.rabi.matrimony.controller.LoginController;
import com.rabi.matrimony.controller.ProfileSearchController;
import com.rabi.matrimony.controller.SignupController;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest
class SecurityHardeningIntegrationTest {

    @Autowired WebApplicationContext context;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void writesProtectiveHeadersOnApiResponsesAndHstsOnHttps() throws Exception {
        mvc.perform(get(LoginController.CSRF_PATH))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Permissions-Policy", containsString("camera=()")))
                .andExpect(header().string("Cross-Origin-Resource-Policy", "same-origin"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().doesNotExist("Strict-Transport-Security"));
        mvc.perform(get(LoginController.CSRF_PATH).secure(true))
                .andExpect(header().string("Strict-Transport-Security", containsString("max-age=")));
    }

    @Test
    void rejectsAnonymousReadsWithoutCreatingASession() throws Exception {
        for (String path : new String[]{LoginController.SESSION_PATH, ProfileSearchController.PATH}) {
            var result = mvc.perform(get(path)).andExpect(status().isUnauthorized()).andReturn();
            assertNull(result.getRequest().getSession(false), path);
        }
    }

    @Test
    void acceptsSameOriginAndRejectsCrossOriginBeforeAccess() throws Exception {
        mvc.perform(get(LoginController.CSRF_PATH).header(HttpHeaders.ORIGIN, "http://localhost"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        mvc.perform(get(LoginController.CSRF_PATH).header(HttpHeaders.ORIGIN, "https://other.example"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        mvc.perform(options(SignupController.SIGNUP_PATH)
                        .header(HttpHeaders.ORIGIN, "https://other.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "X-CSRF-TOKEN"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        mvc.perform(post(SignupController.SIGNUP_PATH).with(csrf().asHeader())
                        .header(HttpHeaders.ORIGIN, "https://other.example")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"bad\"}"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    void requiresCsrfOnSignupAndResendEvenBeforeLogin() throws Exception {
        for (String path : new String[]{SignupController.SIGNUP_PATH, SignupController.RESEND_PATH}) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"bad\"}"))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_FAILED"));
            mvc.perform(post(path).with(csrf().asHeader().useInvalidToken())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"bad\"}"))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_FAILED"));
            mvc.perform(post(path).with(csrf().asHeader())
                            .header(HttpHeaders.ORIGIN, "http://localhost")
                            .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"bad\"}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
    }
}
