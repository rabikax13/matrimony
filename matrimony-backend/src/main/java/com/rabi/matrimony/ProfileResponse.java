package com.rabi.matrimony;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

record ProfileResponse(
        UUID id,
        String fullName,
        ProfileRequest.Gender gender,
        LocalDate dateOfBirth,
        String maritalStatus,
        int heightCm,
        String city,
        String education,
        String occupation,
        BigDecimal annualIncome,
        String aboutMe,
        String approvalStatus,
        boolean reviewConfirmed,
        String moderationReason,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {
}
