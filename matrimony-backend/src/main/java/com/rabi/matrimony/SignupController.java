package com.rabi.matrimony;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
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
    private final MobileOtpService mobileOtp;
    private final AccountSessionService sessions;

    SignupController(SignupService signupService, EmailOtpService otpService, MobileOtpService mobileOtp,
                     AccountSessionService sessions) {
        this.signupService = signupService;
        this.otpService = otpService;
        this.mobileOtp = mobileOtp;
        this.sessions = sessions;
    }

    @PostMapping(RESEND_PATH)
    ResponseEntity<Void> resend(@Valid @RequestBody AuthContactRequest request) {
        if (request.getMobile() != null) {
            mobileOtp.send(request.getMobile(), MobileOtpService.Purpose.SIGNUP);
        } else {
            otpService.send(request.getEmail());
        }
        return codeRequestAccepted(request.getMobile() != null && mobileOtp.demo());
    }

    @PostMapping(VERIFY_PATH)
    ResponseEntity<ApiError> verify(@Valid @RequestBody VerifyOtpRequest request,
                                    HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        var accountId = request.getMobile() == null
                ? otpService.verifySignup(request.getEmail(), request.getCode())
                : mobileOtp.verifySignup(request.getMobile(), request.getCode());
        if (accountId.isEmpty()) {
            return invalidOtp();
        }
        sessions.open(accountId.get(), "MEMBER", httpRequest, httpResponse);
        return ResponseEntity.noContent().build();
    }

    static ResponseEntity<ApiError> invalidOtp() {
        return ResponseEntity.badRequest().body(new ApiError("INVALID_OTP",
                "The verification code could not be accepted.",
                Map.of("code", List.of("Use the latest code for the contact you entered. Expired codes and codes with five failed attempts require a new code."))));
    }

    @PostMapping(SIGNUP_PATH)
    ResponseEntity<Void> signup(@Valid @RequestBody SignupRequest request, HttpServletRequest httpRequest) {
        try {
            if (request.getMobile() == null) {
                signupService.registerPendingMember(request.getEmail(), request.getConsentVersion(), httpRequest.getRemoteAddr());
            } else {
                signupService.registerPendingMobile(request.getMobile(), request.getConsentVersion(), httpRequest.getRemoteAddr());
            }
        } catch (SignupService.ContactAlreadyRegisteredException ignored) {
            // Resume pending signups after the cooldown. Active accounts receive the same response.
            return resend(request);
        }
        return codeRequestAccepted(request.getMobile() != null && mobileOtp.demo());
    }

    static ResponseEntity<Void> codeRequestAccepted(boolean demoMobile) {
        var response = ResponseEntity.accepted()
                .header("Retry-After", Integer.toString(EmailOtpService.RESEND_SECONDS));
        if (demoMobile) response.header("X-Matrimony-OTP-Delivery", "mailpit");
        return response.build();
    }
}
