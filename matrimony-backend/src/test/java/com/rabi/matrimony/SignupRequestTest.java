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
    void requiresOneContactWhenEmailMissingAndNoMobile() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            for (String email : new String[] {null, "", "   "}) {
                var violations = validator.validate(requestWith(email));
                assertTrue(violations.stream().anyMatch(violation ->
                        violation.getPropertyPath().toString().equals("singleContact")
                                && violation.getMessage().equals("Enter either an email address or an Indian mobile number")));
            }
        }
    }

    @Test
    void normalizesIndianMobileAndRejectsTwoContactsOrNonMobileNumbers() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var request = requestWith(null);
            request.setMobile(" +91 98765-43210 ");
            assertEquals("+919876543210", request.getMobile());
            assertTrue(validator.validate(request).isEmpty());

            request.setEmail("demo@example.com");
            assertTrue(validator.validate(request).stream().anyMatch(violation ->
                    violation.getPropertyPath().toString().equals("singleContact")));

            request.setEmail(null);
            request.setMobile("+915876543210");
            assertTrue(validator.validate(request).stream().anyMatch(violation ->
                    violation.getPropertyPath().toString().equals("mobile")));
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
