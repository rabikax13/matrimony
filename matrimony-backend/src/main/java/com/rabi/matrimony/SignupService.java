package com.rabi.matrimony;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
class SignupService {

    private final JdbcClient jdbc;
    private final EmailCryptoService emailCrypto;

    private final EmailOtpService otpService;
    private final MobileOtpService mobileOtp;

    SignupService(JdbcClient jdbc, EmailCryptoService emailCrypto, EmailOtpService otpService, MobileOtpService mobileOtp) {
        this.jdbc = jdbc;
        this.emailCrypto = emailCrypto;
        this.otpService = otpService;
        this.mobileOtp = mobileOtp;
    }

    @Transactional
    public void registerPendingMember(String email, String consentVersion, String signupIp) {
        UUID accountId = newAccount(signupIp);
        int inserted = jdbc.sql("""
                INSERT INTO account_private (account_id, email_encrypted, email_hash)
                VALUES (:id, :encryptedEmail, :emailHash)
                ON CONFLICT (email_hash) DO NOTHING
                """)
                .param("id", accountId)
                .param("encryptedEmail", emailCrypto.encrypt(email))
                .param("emailHash", emailCrypto.hashForLookup(email))
                .update();

        if (inserted == 0) throw new ContactAlreadyRegisteredException();
        recordConsent(accountId, consentVersion);
        otpService.send(email);
    }

    @Transactional
    public void registerPendingMobile(String mobile, String consentVersion, String signupIp) {
        mobileOtp.requireAvailable();
        UUID accountId = newAccount(signupIp);
        int inserted = jdbc.sql("""
                INSERT INTO account_private (account_id, login_mobile_encrypted, login_mobile_hash, login_mobile_method)
                VALUES (:id, :encrypted, :hash, :method)
                ON CONFLICT (login_mobile_hash, login_mobile_method) DO NOTHING
                """).param("id", accountId).param("encrypted", emailCrypto.encryptContactNumber(mobile))
                .param("hash", emailCrypto.hashMobileForLookup(mobile)).param("method", mobileOtp.method()).update();
        if (inserted == 0) throw new ContactAlreadyRegisteredException();
        recordConsent(accountId, consentVersion);
        mobileOtp.send(mobile, MobileOtpService.Purpose.SIGNUP);
    }

    private UUID newAccount(String signupIp) {
        UUID accountId = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO accounts (id, role, status, signup_ip)
                VALUES (:id, 'MEMBER', 'PENDING', CAST(:signupIp AS inet))
                """).param("id", accountId).param("signupIp", signupIp).update();
        return accountId;
    }

    private void recordConsent(UUID accountId, String consentVersion) {
        jdbc.sql("""
                INSERT INTO consents (account_id, consent_version, consent_accepted, marriage_intent_confirmed)
                VALUES (:id, :consentVersion, true, true)
                """)
                .param("id", accountId)
                .param("consentVersion", consentVersion)
                .update();
    }

    static class ContactAlreadyRegisteredException extends RuntimeException {
    }
}
