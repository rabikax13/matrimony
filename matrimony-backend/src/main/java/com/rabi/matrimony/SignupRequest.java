package com.rabi.matrimony;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public class SignupRequest extends AuthContactRequest {

    static final String CONSENT_VERSION = "signup-v2";

    @AssertTrue(message = "Accept the data-use notice to continue")
    private boolean consentAccepted;

    @AssertTrue(message = "Confirm that you are here to seek marriage")
    private boolean marriageIntentConfirmed;

    @NotBlank(message = "A consent version is required")
    @Pattern(regexp = CONSENT_VERSION, message = "Reload the signup page to review the current notice")
    private String consentVersion;

    public void setConsentAccepted(boolean consentAccepted) {
        this.consentAccepted = consentAccepted;
    }

    public void setMarriageIntentConfirmed(boolean marriageIntentConfirmed) {
        this.marriageIntentConfirmed = marriageIntentConfirmed;
    }

    public String getConsentVersion() {
        return consentVersion;
    }

    public void setConsentVersion(String consentVersion) {
        this.consentVersion = consentVersion;
    }
}
