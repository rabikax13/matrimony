package com.rabi.matrimony.dto.request;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SignupRequest(
        @Email(message = "Enter a valid email address")
        @Size(max = 254, message = "Use an email address of at most 254 characters") String email,
        @Pattern(regexp = AuthContactRequest.INDIAN_MOBILE,
                message = "Enter a valid 10-digit Indian mobile number") String mobile,
        @AssertTrue(message = "Accept the data-use notice to continue") Boolean consentAccepted,
        @AssertTrue(message = "Confirm that you are here to seek marriage") Boolean marriageIntentConfirmed,
        @NotBlank(message = "A consent version is required")
        @Pattern(regexp = SignupRequest.CONSENT_VERSION,
                message = "Reload the signup page to review the current notice") String consentVersion) {

    public static final String CONSENT_VERSION = "signup-v2";

    public SignupRequest {
        email = AuthContactRequest.normalizeEmail(email);
        mobile = AuthContactRequest.normalizeMobile(mobile);
        consentAccepted = Boolean.TRUE.equals(consentAccepted);
        marriageIntentConfirmed = Boolean.TRUE.equals(marriageIntentConfirmed);
    }

    @AssertTrue(message = "Enter either an email address or an Indian mobile number")
    public boolean isSingleContact() {
        return (email == null) != (mobile == null);
    }

    public String getEmail() { return email; }
    public String getMobile() { return mobile; }
    public String getConsentVersion() { return consentVersion; }
}
