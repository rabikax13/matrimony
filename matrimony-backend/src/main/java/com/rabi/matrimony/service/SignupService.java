package com.rabi.matrimony.service;

import com.rabi.matrimony.constants.OtpPurpose;
import com.rabi.matrimony.entity.AccountEntity;
import com.rabi.matrimony.entity.ConsentEntity;
import com.rabi.matrimony.repository.AccountPrivateRepository;
import com.rabi.matrimony.repository.AccountRepository;
import com.rabi.matrimony.repository.ConsentRepository;
import com.rabi.matrimony.security.EmailCryptoService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

@Service
public class SignupService {

    private final AccountRepository accounts;
    private final AccountPrivateRepository privateAccounts;
    private final ConsentRepository consents;
    private final EmailCryptoService crypto;
    private final EmailOtpService emailOtp;
    private final MobileOtpService mobileOtp;
    private final TransactionTemplate registration;

    SignupService(AccountRepository accounts, AccountPrivateRepository privateAccounts, ConsentRepository consents,
                  EmailCryptoService crypto, EmailOtpService emailOtp, MobileOtpService mobileOtp,
                  PlatformTransactionManager transactions) {
        this.accounts = accounts;
        this.privateAccounts = privateAccounts;
        this.consents = consents;
        this.crypto = crypto;
        this.emailOtp = emailOtp;
        this.mobileOtp = mobileOtp;
        this.registration = new TransactionTemplate(transactions);
    }

    public void requestCode(String email, String mobile, String consentVersion, String signupIp) {
        if (mobile != null) mobileOtp.requireAvailable();
        try {
            registration.executeWithoutResult(transaction -> {
                UUID accountId = UUID.randomUUID();
                accounts.saveAndFlush(new AccountEntity(accountId, signupIp));
                int inserted = mobile == null
                        ? privateAccounts.insertEmailCredential(accountId, crypto.encrypt(email), crypto.hashForLookup(email))
                        : privateAccounts.insertMobileCredential(accountId, crypto.encryptContactNumber(mobile),
                                crypto.hashMobileForLookup(mobile), mobileOtp.method());
                if (inserted == 0) throw new ContactAlreadyRegisteredException();

                consents.save(new ConsentEntity(accountId, consentVersion));
                sendCode(email, mobile);
            });
        } catch (ContactAlreadyRegisteredException ignored) {
            // The unneeded account has been rolled back. Resume any matching pending signup.
            sendCode(email, mobile);
        }
    }

    public void sendCode(String email, String mobile) {
        if (mobile == null) emailOtp.send(email);
        else mobileOtp.send(mobile, OtpPurpose.SIGNUP);
    }

    private static class ContactAlreadyRegisteredException extends RuntimeException {}
}
