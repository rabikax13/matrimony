package com.rabi.matrimony.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record PhoneNumberRequest(@NotBlank @Pattern(regexp = "\\+[1-9][0-9]{7,14}",
        message = "Enter your number with its country code, such as +91, and without spaces.") String phone) {}
