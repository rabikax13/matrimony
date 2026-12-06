package com.rabi.matrimony.dto.request;

import com.rabi.matrimony.utils.ProfileHeight;
import com.rabi.matrimony.constants.Gender;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record ProfileSearchRequest(
        Gender gender,
        @Min(18) @Max(150) Integer minAge,
        @Min(18) @Max(150) Integer maxAge,
        @Min(value = ProfileHeight.MIN_CM, message = ProfileHeight.ERROR)
        @Max(value = ProfileHeight.MAX_CM, message = ProfileHeight.ERROR) Integer minHeightCm,
        @Min(value = ProfileHeight.MIN_CM, message = ProfileHeight.ERROR)
        @Max(value = ProfileHeight.MAX_CM, message = ProfileHeight.ERROR) Integer maxHeightCm,
        @Size(max = 100) String city,
        @Size(max = 150) String education,
        @Size(max = 50) String maritalStatus,
        @Min(1) @Max(50) Integer size,
        @Size(max = 128) String cursor) {
    public ProfileSearchRequest withoutPagination() {
        return new ProfileSearchRequest(gender, minAge, maxAge, minHeightCm, maxHeightCm,
                city, education, maritalStatus, null, null);
    }
}
