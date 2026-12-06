package com.rabi.matrimony.dto.request;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record VerifyOtpRequest(
        @Email(message = "Enter a valid email address")
        @Size(max = 254, message = "Use an email address of at most 254 characters") String email,
        @Pattern(regexp = AuthContactRequest.INDIAN_MOBILE,
                message = "Enter a valid 10-digit Indian mobile number") String mobile,
        @NotBlank(message = "Code is required")
        @Pattern(regexp = "[0-9]{6}", message = "Enter the six-digit code") String code) {

    public VerifyOtpRequest {
        email = AuthContactRequest.normalizeEmail(email);
        mobile = AuthContactRequest.normalizeMobile(mobile);
    }

    @AssertTrue(message = "Enter either an email address or an Indian mobile number")
    public boolean isSingleContact() {
        return (email == null) != (mobile == null);
    }

    public String getEmail() { return email; }
    public String getMobile() { return mobile; }
    public String getCode() { return code; }
}
