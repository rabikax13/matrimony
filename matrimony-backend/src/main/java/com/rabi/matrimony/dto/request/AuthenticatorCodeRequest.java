package com.rabi.matrimony.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record AuthenticatorCodeRequest(
        @NotBlank(message = "Authenticator code is required")
        @Pattern(regexp = "[0-9]{6}", message = "Enter the six-digit authenticator code")
        String code) {}
