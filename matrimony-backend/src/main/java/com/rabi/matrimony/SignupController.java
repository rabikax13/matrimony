package com.rabi.matrimony;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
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
    @ResponseStatus(HttpStatus.ACCEPTED)
    void resend(@Valid @RequestBody SignupRequest request) {
        otpService.send(request.getEmail());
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
                Map.of("code", List.of("Check the code or request a new one."))));
    }

    @PostMapping(SIGNUP_PATH)
    @ResponseStatus(HttpStatus.ACCEPTED)
    void signup(@Valid @RequestBody SignupRequest request) {
        try {
            signupService.registerPendingMember(request.getEmail());
        } catch (SignupService.EmailAlreadyRegisteredException ignored) {
            // Use the same response for new and existing addresses.
        }
    }
}
