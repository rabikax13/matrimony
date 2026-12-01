package com.rabi.matrimony;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SignupController {

    static final String SIGNUP_PATH = "/api/auth/signup";

    static final String RESEND_PATH = "/api/auth/resend-otp";
    static final String VERIFY_PATH = "/api/auth/verify-otp";

    private final SignupService signupService;
    private final EmailOtpService otpService;

    SignupController(SignupService signupService, EmailOtpService otpService) {
        this.signupService = signupService;
        this.otpService = otpService;
    }

    @PostMapping(RESEND_PATH)
    ResponseEntity<Void> resend(@Valid @RequestBody EmailRequest request) {
        otpService.send(request.getEmail());
        return codeRequestAccepted();
    }

    @PostMapping(VERIFY_PATH)
    ResponseEntity<ApiError> verify(@Valid @RequestBody VerifyEmailOtpRequest request) {
        if (otpService.verify(request.email(), request.code())) {
            return ResponseEntity.noContent().build();
        }
        return invalidOtp();
    }

    static ResponseEntity<ApiError> invalidOtp() {
        return ResponseEntity.badRequest().body(new ApiError("INVALID_OTP",
                "The verification code could not be accepted.",
                Map.of("code", List.of("Use the latest code for this email. Expired codes and codes with five failed attempts require a new code."))));
    }

    @PostMapping(SIGNUP_PATH)
    ResponseEntity<Void> signup(@Valid @RequestBody SignupRequest request, HttpServletRequest httpRequest) {
        try {
            signupService.registerPendingMember(request.getEmail(), request.getConsentVersion(), httpRequest.getRemoteAddr());
        } catch (SignupService.EmailAlreadyRegisteredException ignored) {
            // Resume pending signups after the cooldown. Active accounts receive the same response.
            otpService.send(request.getEmail());
        }
        return codeRequestAccepted();
    }

    static ResponseEntity<Void> codeRequestAccepted() {
        return ResponseEntity.accepted()
                .header("Retry-After", Integer.toString(EmailOtpService.RESEND_SECONDS))
                .build();
    }
}
