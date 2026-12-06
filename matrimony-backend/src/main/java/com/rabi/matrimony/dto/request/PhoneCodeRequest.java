package com.rabi.matrimony.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record PhoneCodeRequest(@NotBlank @Pattern(regexp = "[0-9]{6}", message = "Enter the six-digit phone code.") String code) {}
