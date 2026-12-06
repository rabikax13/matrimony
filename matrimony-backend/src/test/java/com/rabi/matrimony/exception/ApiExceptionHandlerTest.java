package com.rabi.matrimony.exception;

import com.rabi.matrimony.dto.request.SignupRequest;

import jakarta.validation.Valid;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.sql.SQLException;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class ApiExceptionHandlerTest {

    private final MockMvc mvc = standaloneSetup(new ValidationTestController())
            .setControllerAdvice(new GlobalExceptionHandler())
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
    void returnsAValidationErrorWhenBothOrNeitherContactIsSet() throws Exception {
        for (String body : new String[] {"{}", """
                {"email":"demo@example.test","mobile":"+918765432109"}
                """}) {
            mvc.perform(post("/test/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.singleContact[0]")
                            .value("Enter either an email address or an Indian mobile number"));
        }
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

    @Test
    void returnsAnActionableErrorWhenPostgreSqlIsUnavailable() throws Exception {
        mvc.perform(post("/test/database"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DATABASE_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value(
                        "The app could not connect to PostgreSQL. Check that the database is running, then try again."));
    }

    @Test
    void returnsTheSameErrorWhenTheDatabaseConnectionClosesMidRequest() throws Exception {
        mvc.perform(post("/test/database-closed"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DATABASE_UNAVAILABLE"));
    }

    @RestController
    static class ValidationTestController {
        @PostMapping("/test/signup")
        void signup(@Valid @RequestBody SignupRequest request) {
        }

        @PostMapping("/test/database")
        void database() {
            throw new CannotGetJdbcConnectionException("Test database is offline");
        }

        @PostMapping("/test/database-closed")
        void closedConnection() {
            throw new JpaSystemException(new IllegalStateException("Rollback failed", new SQLException("Connection is closed")));
        }
    }
}
