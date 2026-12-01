package com.rabi.matrimony;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

record VerifySignupOtpRequest(
        @NotBlank(message = "Email is required")
        @Email(message = "Enter a valid email address") String email,
        @NotBlank(message = "Code is required")
        @Pattern(regexp = "[0-9]{6}", message = "Enter the six-digit code") String code) {
}
