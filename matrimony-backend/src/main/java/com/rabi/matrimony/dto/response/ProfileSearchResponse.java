package com.rabi.matrimony.dto.response;

import com.rabi.matrimony.constants.VerificationBadge;

import com.rabi.matrimony.constants.Gender;

import java.util.List;
import java.util.UUID;

public record ProfileSearchResponse(List<ProfileSummary> profiles, String nextCursor) {

    public record ProfileSummary(UUID id, String fullName, Gender gender, int age,
                          String maritalStatus, int heightCm, String city, String education, String occupation,
                          Integer matchScore, String previewUrl, boolean photoReviewed, VerificationBadge verificationBadge) {
    }
}
