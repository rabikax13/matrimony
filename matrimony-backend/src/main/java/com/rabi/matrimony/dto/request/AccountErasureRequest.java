package com.rabi.matrimony.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record AccountErasureRequest(
        @NotNull @Pattern(regexp = "DELETE", message = "Type DELETE to confirm.") String confirmation
) {}
