package com.rabi.matrimony.dto.response;

import com.rabi.matrimony.constants.Gender;

public record PartnerPreferencesResponse(
        Gender preferredGender, Integer minAge, Integer maxAge, Integer minHeightCm,
        Integer maxHeightCm, String preferredCity, String preferredEducation,
        String preferredMaritalStatus) {}
