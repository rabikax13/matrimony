package com.rabi.matrimony.dto.request;

import jakarta.validation.constraints.AssertTrue;

public record IdentityConsentRequest(@AssertTrue(message = "Consent to the identity check to continue.") boolean consentAccepted) {}
