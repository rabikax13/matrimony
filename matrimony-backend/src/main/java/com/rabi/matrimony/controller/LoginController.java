package com.rabi.matrimony.controller;

import com.rabi.matrimony.constants.OtpPurpose;
import com.rabi.matrimony.constants.AppConstants;
import com.rabi.matrimony.dto.response.AdminLoginResponse;
import com.rabi.matrimony.dto.response.CsrfResponse;
import com.rabi.matrimony.exception.ApiFailure;
import com.rabi.matrimony.exception.BadRequest;
import com.rabi.matrimony.dto.response.AccountSessionResponse;
import com.rabi.matrimony.dto.request.AuthContactRequest;
import com.rabi.matrimony.dto.request.AuthenticatorCodeRequest;
import com.rabi.matrimony.dto.request.VerifyOtpRequest;
import com.rabi.matrimony.constants.AccountRole;
import com.rabi.matrimony.security.AccountSessionService;
import com.rabi.matrimony.security.AdminLoginChallengeService;
import com.rabi.matrimony.security.AdminTotp;
import com.rabi.matrimony.service.EmailOtpService;
import com.rabi.matrimony.service.MobileOtpService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class LoginController {

    public static final String LOGIN_PATH = AppConstants.AUTH_LOGIN;
    public static final String VERIFY_PATH = AppConstants.AUTH_LOGIN_VERIFY;
    public static final String CSRF_PATH = AppConstants.AUTH_CSRF;
    public static final String ADMIN_VERIFY_PATH = AppConstants.AUTH_ADMIN_VERIFY;

    public static final String LOGOUT_PATH = AppConstants.AUTH_LOGOUT;
    public static final String SESSION_PATH = AppConstants.AUTH_SESSION;
    public static final String ADMIN_SESSION_PATH = AppConstants.ADMIN_SESSION;

    private final EmailOtpService otpService;
    private final MobileOtpService mobileOtp;
    private final AccountSessionService sessions;

    private final AdminTotp adminTotp;
    private final AdminLoginChallengeService adminLogin;

    LoginController(EmailOtpService otpService, MobileOtpService mobileOtp, AccountSessionService sessions,
                    AdminTotp adminTotp, AdminLoginChallengeService adminLogin) {
        this.otpService = otpService;
        this.mobileOtp = mobileOtp;
        this.sessions = sessions;
        this.adminTotp = adminTotp;
        this.adminLogin = adminLogin;
    }

    @GetMapping(CSRF_PATH)
    CsrfResponse csrf(CsrfToken csrfToken) {
        return new CsrfResponse(csrfToken.getHeaderName(), csrfToken.getToken());
    }

    @PostMapping(LOGIN_PATH)
    ResponseEntity<Void> login(@Valid @RequestBody AuthContactRequest request) {
        if (request.getMobile() == null) {
            otpService.sendLogin(request.getEmail());
        } else {
            mobileOtp.send(request.getMobile(), OtpPurpose.LOGIN);
        }
        return SignupController.codeRequestAccepted(request.getMobile() != null && mobileOtp.demo());
    }

    @PostMapping(VERIFY_PATH)
    ResponseEntity<AdminLoginResponse> verify(@Valid @RequestBody VerifyOtpRequest request,
                                    HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        var verified = request.getMobile() == null
                ? otpService.verifyLogin(request.getEmail(), request.getCode())
                : mobileOtp.verifyLogin(request.getMobile(), request.getCode());
        if (verified.isEmpty()) {
            throw SignupController.invalidOtp();
        }

        var account = verified.get();
        AccountRole role = AccountRole.valueOf(account.role());
        if (role == AccountRole.ADMIN) {
            sessions.clear(httpRequest, httpResponse);
            if (!adminTotp.configured(account.id())) {
                throw new ApiFailure(HttpStatus.FORBIDDEN, "ADMIN_TOTP_NOT_CONFIGURED",
                        "Ask an operator to configure your authenticator.");
            }
            adminLogin.start(account.id(), httpResponse);
            return ResponseEntity.accepted().body(new AdminLoginResponse("ADMIN_TOTP"));
        }
        sessions.open(account.id(), role, httpRequest, httpResponse);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(ADMIN_VERIFY_PATH)
    ResponseEntity<Void> verifyAdministrator(@Valid @RequestBody AuthenticatorCodeRequest request,
                                                 HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        var result = adminLogin.verify(httpRequest, httpResponse, request.code());
        if (result.accountId() != null) {
            sessions.open(result.accountId(), AccountRole.ADMIN, httpRequest, httpResponse);
            return ResponseEntity.noContent().build();
        }
        if (!result.retryable()) {
            throw new BadRequest("ADMIN_CHALLENGE_EXPIRED", "Request a new login code to try again.");
        }
        String message = "Enter the current code from your authenticator.";
        throw new BadRequest("INVALID_AUTHENTICATOR_CODE", message, Map.of("code", List.of(message)));
    }

    @PostMapping(LOGOUT_PATH)
    ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        sessions.clear(request, response);
        return ResponseEntity.noContent().build();
    }

    @GetMapping(ADMIN_SESSION_PATH)
    AccountSessionResponse adminSession() {
        return sessions.currentAdmin();
    }

    @GetMapping(SESSION_PATH)
    AccountSessionResponse session() {
        return sessions.current();
    }
}
