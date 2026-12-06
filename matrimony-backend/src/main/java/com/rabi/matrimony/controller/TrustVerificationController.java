package com.rabi.matrimony.controller;

import com.rabi.matrimony.dto.response.IdentityCheckResponse;
import com.rabi.matrimony.dto.response.VerificationStatus;
import com.rabi.matrimony.dto.request.IdentityConsentRequest;
import com.rabi.matrimony.dto.request.PhoneCodeRequest;
import com.rabi.matrimony.dto.request.PhoneNumberRequest;

import com.rabi.matrimony.exception.TrustFailure;
import com.rabi.matrimony.service.TrustVerificationService;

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

import java.util.UUID;

@RestController
public class TrustVerificationController {
    public static final String PATH = "/api/account/verification";
    public static final String SEND_PHONE = PATH + "/phone/send";
    public static final String VERIFY_PHONE = PATH + "/phone/check";
    public static final String START_IDENTITY = PATH + "/identity/start";
    public static final String REFRESH_IDENTITY = PATH + "/identity/refresh";

    private final TrustVerificationService trust;

    TrustVerificationController(TrustVerificationService trust) {
        this.trust = trust;
    }

    @GetMapping(PATH)
    VerificationStatus status() {
        return trust.status();
    }

    @PostMapping(SEND_PHONE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    void send(@Valid @RequestBody PhoneNumberRequest request) {
        trust.sendPhoneCode(request.phone());
    }

    @PostMapping(VERIFY_PHONE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void check(@Valid @RequestBody PhoneCodeRequest request) {
        if (!trust.verifyPhone(request.code())) {
            throw new TrustFailure(HttpStatus.BAD_REQUEST, "INVALID_PHONE_OTP",
                    "Use the latest phone code. Request a new code if it expired or you tried five times.");
        }
    }

    @PostMapping(START_IDENTITY)
    IdentityCheckResponse start(@Valid @RequestBody IdentityConsentRequest request) {
        return trust.startIdentity();
    }

    @PostMapping(REFRESH_IDENTITY)
    IdentityCheckResponse refresh() {
        return trust.refreshIdentity();
    }

}
