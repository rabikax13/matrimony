package com.rabi.matrimony;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

record PartnerPreferences(
        ProfileRequest.Gender preferredGender,
        @Min(18) Integer minAge,
        @Min(18) Integer maxAge,
        @Min(value = ProfileHeight.MIN_CM, message = ProfileHeight.ERROR)
        @Max(value = ProfileHeight.MAX_CM, message = ProfileHeight.ERROR)
        @JsonDeserialize(using = ProfileHeight.WholeCentimeters.class) Integer minHeightCm,
        @Min(value = ProfileHeight.MIN_CM, message = ProfileHeight.ERROR)
        @Max(value = ProfileHeight.MAX_CM, message = ProfileHeight.ERROR)
        @JsonDeserialize(using = ProfileHeight.WholeCentimeters.class) Integer maxHeightCm,
        @Size(max = 100) String preferredCity,
        @Size(max = 150) String preferredEducation,
        @Size(max = 50) String preferredMaritalStatus) {
}
