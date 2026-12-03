package com.rabi.matrimony;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
class ContactNumberService {

    private final JdbcClient jdbc;
    private final EmailCryptoService crypto;

    ContactNumberService(JdbcClient jdbc, EmailCryptoService crypto) {
        this.jdbc = jdbc;
        this.crypto = crypto;
    }

    boolean hasNumber(UUID accountId) {
        return jdbc.sql("SELECT contact_number_encrypted IS NOT NULL FROM account_private WHERE account_id = :id")
                .param("id", accountId).query(Boolean.class).optional().orElseThrow(this::missingAccount);
    }

    void save(UUID accountId, String input) {
        String compact = input.strip().replaceAll("[() -]", "");
        String number = compact.matches("[1-9][0-9]{9}") ? "+91" + compact : compact;
        if (!number.matches("\\+[1-9][0-9]{7,14}")) {
            throw new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST,
                    new ApiError("VALIDATION_FAILED", "Check the submitted fields.", Map.of("contactNumber",
                            List.of("Enter a 10-digit Indian number or include your country code, such as +91."))));
        }
        int updated = jdbc.sql("UPDATE account_private SET contact_number_encrypted = :number WHERE account_id = :id")
                .param("number", crypto.encryptContactNumber(number))
                .param("id", accountId).update();
        if (updated == 0) {
            throw missingAccount();
        }
    }

    private ProfileService.ProfileFailure missingAccount() {
        return new ProfileService.ProfileFailure(HttpStatus.NOT_FOUND,
                new ApiError("ACCOUNT_NOT_FOUND", "Your account details could not be found.", Map.of()));
    }
}
