package com.rabi.matrimony.dto.request;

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
            var request = requestWith(null, " +91 98765-43210 ");
            assertEquals("+919876543210", request.getMobile());
            assertTrue(validator.validate(request).isEmpty());

            request = requestWith("demo@example.com", " +91 98765-43210 ");
            assertTrue(validator.validate(request).stream().anyMatch(violation ->
                    violation.getPropertyPath().toString().equals("singleContact")));

            request = requestWith(null, "+915876543210");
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
        return requestWith(email, null);
    }

    private SignupRequest requestWith(String email, String mobile) {
        return new SignupRequest(email, mobile, true, true, SignupRequest.CONSENT_VERSION);
    }
}
