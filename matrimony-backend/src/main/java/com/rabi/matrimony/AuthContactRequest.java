package com.rabi.matrimony;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class AuthContactRequest {

    private static final String INDIAN_MOBILE = "\\+91[6-9][0-9]{9}";

    @Email(message = "Enter a valid email address")
    @Size(max = 254, message = "Use an email address of at most 254 characters")
    private String email;

    @Pattern(regexp = INDIAN_MOBILE, message = "Enter a valid 10-digit Indian mobile number")
    private String mobile;

    @AssertTrue(message = "Enter either an email address or an Indian mobile number")
    public boolean isSingleContact() {
        return (email == null) != (mobile == null);
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email == null || email.isBlank() ? null : email.trim();
    }

    public String getMobile() {
        return mobile;
    }

    public void setMobile(String mobile) {
        this.mobile = mobile == null || mobile.isBlank() ? null : normalizeMobile(mobile);
    }

    static String normalizeMobile(String value) {
        if (value.length() > 32) return value;
        String compact = value.replaceAll("[ ().-]", "");
        return compact.matches("[0-9]{10}") ? "+91" + compact : compact;
    }
}
