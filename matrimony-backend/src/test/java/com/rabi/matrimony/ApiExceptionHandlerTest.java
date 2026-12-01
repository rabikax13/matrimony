package com.rabi.matrimony;

import jakarta.validation.Valid;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class ApiExceptionHandlerTest {

    private final MockMvc mvc = standaloneSetup(new ValidationTestController())
            .setControllerAdvice(new ApiExceptionHandler())
            .build();

    @Test
    void returnsAnEmailFieldErrorForMalformedEmail() throws Exception {
        mvc.perform(post("/test/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"invalid-email"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Check the submitted fields."))
                .andExpect(jsonPath("$.fieldErrors.email[0]").value("Enter a valid email address"));
    }

    @Test
    void returnsAnEmailFieldErrorForMissingEmail() throws Exception {
        mvc.perform(post("/test/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.email[0]").value("Email is required"));
    }

    @Test
    void returnsTheSameErrorFormatForUnreadableJson() throws Exception {
        mvc.perform(post("/test/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST_BODY"))
                .andExpect(jsonPath("$.message").value("Send a valid JSON request body."))
                .andExpect(jsonPath("$.fieldErrors").isEmpty());
    }

    @RestController
    static class ValidationTestController {
        @PostMapping("/test/signup")
        void signup(@Valid @RequestBody SignupRequest request) {
        }
    }
}
