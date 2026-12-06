package com.rabi.matrimony.controller;

import com.rabi.matrimony.constants.AppConstants;
import com.rabi.matrimony.exception.BadRequest;
import com.rabi.matrimony.dto.request.AuthContactRequest;
import com.rabi.matrimony.dto.request.SignupRequest;
import com.rabi.matrimony.dto.request.VerifyOtpRequest;
import com.rabi.matrimony.constants.AccountRole;
import com.rabi.matrimony.security.AccountSessionService;
import com.rabi.matrimony.service.EmailOtpService;
import com.rabi.matrimony.service.MobileOtpService;
import com.rabi.matrimony.service.SignupService;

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
public class SignupController {

    public static final String SIGNUP_PATH = AppConstants.AUTH_SIGNUP;

    public static final String RESEND_PATH = AppConstants.AUTH_SIGNUP_RESEND;
    public static final String VERIFY_PATH = AppConstants.AUTH_SIGNUP_VERIFY;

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
        signupService.sendCode(request.getEmail(), request.getMobile());
        return codeRequestAccepted(request.getMobile() != null && mobileOtp.demo());
    }

    @PostMapping(VERIFY_PATH)
    ResponseEntity<Void> verify(@Valid @RequestBody VerifyOtpRequest request,
                                    HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        var accountId = request.getMobile() == null
                ? otpService.verifySignup(request.getEmail(), request.getCode())
                : mobileOtp.verifySignup(request.getMobile(), request.getCode());
        if (accountId.isEmpty()) {
            throw invalidOtp();
        }
        sessions.open(accountId.get(), AccountRole.MEMBER, httpRequest, httpResponse);
        return ResponseEntity.noContent().build();
    }

    static BadRequest invalidOtp() {
        return new BadRequest("INVALID_OTP", "The verification code could not be accepted.",
                Map.of("code", List.of("Use the latest code for the contact you entered. "
                        + "Expired codes and codes with five failed attempts require a new code.")));
    }

    @PostMapping(SIGNUP_PATH)
    ResponseEntity<Void> signup(@Valid @RequestBody SignupRequest request, HttpServletRequest httpRequest) {
        signupService.requestCode(request.getEmail(), request.getMobile(), request.getConsentVersion(),
                httpRequest.getRemoteAddr());
        return codeRequestAccepted(request.getMobile() != null && mobileOtp.demo());
    }

    static ResponseEntity<Void> codeRequestAccepted(boolean demoMobile) {
        var response = ResponseEntity.accepted()
                .header(org.springframework.http.HttpHeaders.RETRY_AFTER, Integer.toString(EmailOtpService.RESEND_SECONDS));
        if (demoMobile) response.header(AppConstants.OTP_DELIVERY_HEADER, "mailpit");
        return response.build();
    }
}
