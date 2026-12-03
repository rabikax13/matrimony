package com.rabi.matrimony;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;

@Service
class ApprovedMemberProfiles {

    static final String APPROVED_ACTIVE_MEMBER = "p.approval_status = 'APPROVED' AND a.status = 'ACTIVE' AND a.role = 'MEMBER'";

    private final JdbcClient jdbc;

    ApprovedMemberProfiles(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    UUID requireViewer(UUID accountId) {
        return jdbc.sql("""
                SELECT p.id FROM profiles p JOIN accounts a ON a.id = p.account_id
                WHERE p.account_id = :accountId AND
                """ + APPROVED_ACTIVE_MEMBER).param("accountId", accountId).query(UUID.class).optional()
                .orElseThrow(() -> new ProfileService.ProfileFailure(HttpStatus.FORBIDDEN,
                        new ApiError("PROFILE_APPROVAL_REQUIRED",
                                "Your profile must be approved before you can search or use interests.", Map.of())));
    }

    static ProfileService.ProfileFailure unavailable() {
        return new ProfileService.ProfileFailure(HttpStatus.NOT_FOUND,
                new ApiError("PROFILE_NOT_FOUND", "This profile is unavailable.", Map.of()));
    }
}
