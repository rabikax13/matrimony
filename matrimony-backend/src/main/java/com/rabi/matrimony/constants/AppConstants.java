package com.rabi.matrimony.constants;

public final class AppConstants {

    private static final String AUTH = "/api/auth";

    public static final String AUTH_SIGNUP = AUTH + "/signup";
    public static final String AUTH_SIGNUP_RESEND = AUTH + "/resend-otp";
    public static final String AUTH_SIGNUP_VERIFY = AUTH + "/verify-otp";
    public static final String AUTH_LOGIN = AUTH + "/login";
    public static final String AUTH_LOGIN_VERIFY = AUTH_LOGIN + "/verify-otp";
    public static final String AUTH_ADMIN_VERIFY = AUTH + "/admin/verify-totp";
    public static final String AUTH_CSRF = AUTH + "/csrf";
    public static final String AUTH_LOGOUT = AUTH + "/logout";
    public static final String AUTH_SESSION = AUTH + "/session";
    public static final String ADMIN_SESSION = "/api/admin/session";

    public static final String ACCESS_COOKIE = "MATRIMONY_ACCESS";
    public static final String ADMIN_CHALLENGE_COOKIE = "MATRIMONY_ADMIN_PENDING";
    public static final String CSRF_COOKIE = "MATRIMONY_CSRF";
    public static final String CSRF_HEADER = "X-CSRF-TOKEN";
    public static final String OTP_DELIVERY_HEADER = "X-Matrimony-OTP-Delivery";

    private AppConstants() {}
}
