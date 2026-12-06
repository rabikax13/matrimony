package com.rabi.matrimony.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ContactNumberRequest(@NotBlank @Size(max = 40) String contactNumber) {}
