package com.rabi.matrimony;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SignupRequestTest {

    @Test
    void acceptsAValidEmail() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            assertTrue(factory.getValidator().validate(requestWith("demo@example.com")).isEmpty());
        }
    }

    @Test
    void requiresAnEmailWhenMissingOrBlank() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            for (String email : new String[] {null, "", "   "}) {
                var violations = validator.validate(requestWith(email));
                assertTrue(violations.stream().anyMatch(violation ->
                        violation.getPropertyPath().toString().equals("email")
                                && violation.getMessage().equals("Email is required")));
            }
        }
    }

    @Test
    void rejectsAMalformedEmail() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            var violations = factory.getValidator().validate(requestWith("invalid-email"));
            assertEquals(1, violations.size());
            var violation = violations.iterator().next();
            assertEquals("email", violation.getPropertyPath().toString());
            assertEquals("Enter a valid email address", violation.getMessage());
        }
    }

    private SignupRequest requestWith(String email) {
        SignupRequest request = new SignupRequest();
        request.setEmail(email);
        request.setConsentAccepted(true);
        request.setMarriageIntentConfirmed(true);
        request.setConsentVersion(SignupRequest.CONSENT_VERSION);
        return request;
    }
}
