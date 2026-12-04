package com.rabi.matrimony;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

@RestController
class TrustVerificationController {
    static final String PATH = "/api/account/verification";
    static final String SEND_PHONE = PATH + "/phone/send";
    static final String VERIFY_PHONE = PATH + "/phone/check";
    static final String START_IDENTITY = PATH + "/identity/start";
    static final String REFRESH_IDENTITY = PATH + "/identity/refresh";

    private final TrustVerificationService trust;

    TrustVerificationController(TrustVerificationService trust) {
        this.trust = trust;
    }

    @GetMapping(PATH)
    TrustVerificationService.Status status(Principal user) {
        return trust.status(UUID.fromString(user.getName()));
    }

    @PostMapping(SEND_PHONE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    void send(Principal user, @Valid @RequestBody Phone request) {
        trust.sendPhoneCode(UUID.fromString(user.getName()), request.phone());
    }

    @PostMapping(VERIFY_PHONE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void check(Principal user, @Valid @RequestBody Code request) {
        if (!trust.verifyPhone(UUID.fromString(user.getName()), request.code())) {
            throw new TrustFailure(HttpStatus.BAD_REQUEST, "INVALID_PHONE_OTP",
                    "Use the latest phone code. Request a new code if it expired or you tried five times.");
        }
    }

    @PostMapping(START_IDENTITY)
    TrustVerificationService.IdentityView start(Principal user, @Valid @RequestBody IdentityConsent request) {
        return trust.startIdentity(UUID.fromString(user.getName()));
    }

    @PostMapping(REFRESH_IDENTITY)
    TrustVerificationService.IdentityView refresh(Principal user) {
        return trust.refreshIdentity(UUID.fromString(user.getName()));
    }

    record Phone(@NotBlank @Pattern(regexp = "\\+[1-9][0-9]{7,14}",
            message = "Enter your number with its country code, such as +91, and without spaces.") String phone) {}
    record Code(@NotBlank @Pattern(regexp = "[0-9]{6}", message = "Enter the six-digit phone code.") String code) {}
    record IdentityConsent(@AssertTrue(message = "Consent to the identity check to continue.") boolean consentAccepted) {}
}
