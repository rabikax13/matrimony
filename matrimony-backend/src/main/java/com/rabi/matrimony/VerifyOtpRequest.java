package com.rabi.matrimony;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

class VerifyOtpRequest extends AuthContactRequest {

    @NotBlank(message = "Code is required")
    @Pattern(regexp = "[0-9]{6}", message = "Enter the six-digit code")
    private String code;

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }
}
