package com.rabi.matrimony.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record MatchingSettingsRequest(
        @Min(1) @Max(27) Integer birthStar,
        @Min(1) @Max(4) Integer birthPada,
        boolean shareVisits
) {
    @AssertTrue(message = "Choose both the birth star and its pada, or clear both.")
    @JsonIgnore
    public boolean isBirthDetailsComplete() {
        return (birthStar == null) == (birthPada == null);
    }
}
