package com.rabi.matrimony.dto.request;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AuthContactRequest(
        @Email(message = "Enter a valid email address")
        @Size(max = 254, message = "Use an email address of at most 254 characters") String email,
        @Pattern(regexp = AuthContactRequest.INDIAN_MOBILE,
                message = "Enter a valid 10-digit Indian mobile number") String mobile) {

    static final String INDIAN_MOBILE = "\\+91[6-9][0-9]{9}";

    static String normalizeEmail(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    static String normalizeMobile(String value) {
        if (value == null || value.isBlank()) return null;
        if (value.length() > 32) return value;
        String compact = value.replaceAll("[ ().-]", "");
        return compact.matches("[0-9]{10}") ? "+91" + compact : compact;
    }

    public AuthContactRequest {
        email = AuthContactRequest.normalizeEmail(email);
        mobile = AuthContactRequest.normalizeMobile(mobile);
    }

    @AssertTrue(message = "Enter either an email address or an Indian mobile number")
    public boolean isSingleContact() {
        return (email == null) != (mobile == null);
    }

    public String getEmail() { return email; }
    public String getMobile() { return mobile; }
}
