package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.dto.response.ApiError;
import com.rabi.matrimony.repository.AccountPrivateRepository;
import com.rabi.matrimony.security.EmailCryptoService;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ContactNumberService {

    private final AccountPrivateRepository accounts;
    private final EmailCryptoService crypto;

    ContactNumberService(AccountPrivateRepository accounts, EmailCryptoService crypto) {
        this.accounts = accounts;
        this.crypto = crypto;
    }

    public boolean hasNumber() {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        return accounts.hasContactNumber(accountId)
                .orElseThrow(this::missingAccount);
    }

    @Transactional
    public void save(String input) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        String compact = input.strip().replaceAll("[() -]", "");
        String number = compact.matches("[1-9][0-9]{9}") ? "+91" + compact : compact;
        if (!number.matches("\\+[1-9][0-9]{7,14}")) {
            throw new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST,
                    new ApiError("VALIDATION_FAILED", "Check the submitted fields.", Map.of("contactNumber",
                            List.of("Enter a 10-digit Indian number or include your country code, such as +91."))));
        }
        if (accounts.updateContactNumber(accountId, crypto.encryptContactNumber(number)) == 0) {
            throw missingAccount();
        }
    }

    private ProfileService.ProfileFailure missingAccount() {
        return new ProfileService.ProfileFailure(HttpStatus.NOT_FOUND,
                new ApiError("ACCOUNT_NOT_FOUND", "Your account details could not be found.", Map.of()));
    }
}
