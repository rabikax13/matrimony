package com.rabi.matrimony.dto.request;

import com.rabi.matrimony.dto.request.ProfileSearchRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SaveProfileSearchRequest(
        @NotBlank @Size(max = 80) String name,
        @NotNull @Valid ProfileSearchRequest filters
) {}
