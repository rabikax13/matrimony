package com.rabi.matrimony;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.math.BigDecimal;
import java.time.LocalDate;

record ProfileRequest(
        @NotBlank @Size(max = 150) String fullName,
        @NotNull Gender gender,
        @NotNull LocalDate dateOfBirth,
        @NotBlank @Size(max = 50) String maritalStatus,
        @NotNull @Min(value = ProfileHeight.MIN_CM, message = ProfileHeight.ERROR)
        @Max(value = ProfileHeight.MAX_CM, message = ProfileHeight.ERROR)
        @JsonDeserialize(using = ProfileHeight.WholeCentimeters.class) Integer heightCm,
        @NotBlank @Size(max = 100) String city,
        @NotBlank @Size(max = 150) String education,
        @NotBlank @Size(max = 150) String occupation,
        @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal annualIncome,
        @Size(max = 2000) String aboutMe) {

    enum Gender {
        FEMALE(18),
        MALE(21);

        private final int minimumAge;

        Gender(int minimumAge) {
            this.minimumAge = minimumAge;
        }

        int minimumAge() {
            return minimumAge;
        }
    }
}
