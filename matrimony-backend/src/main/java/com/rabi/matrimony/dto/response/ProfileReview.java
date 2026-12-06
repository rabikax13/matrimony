package com.rabi.matrimony.dto.response;

import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.UUID;

public record ProfileReview(UUID id, String fullName, String gender, LocalDate dateOfBirth, String maritalStatus,
                     int heightCm, String city, String education, String occupation, java.math.BigDecimal annualIncome,
                     String aboutMe, String moderationReason, boolean hasApprovedPhoto, boolean preferencesReady) {}
