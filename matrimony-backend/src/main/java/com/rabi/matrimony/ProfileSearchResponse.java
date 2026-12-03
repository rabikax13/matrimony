package com.rabi.matrimony;

import java.util.List;
import java.util.UUID;

record ProfileSearchResponse(List<ProfileSummary> profiles, String nextCursor) {

    record ProfileSummary(UUID id, String fullName, ProfileRequest.Gender gender, int age,
                          String maritalStatus, int heightCm, String city, String education, String occupation,
                          Integer matchScore) {
    }
}
