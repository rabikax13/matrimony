package com.rabi.matrimony.dto.response;

import com.rabi.matrimony.constants.Gender;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public record ProfileResponse(
        UUID id,
        String fullName,
        Gender gender,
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
