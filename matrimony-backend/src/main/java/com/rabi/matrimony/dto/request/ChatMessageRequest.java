package com.rabi.matrimony.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record ChatMessageRequest(@NotNull UUID id, @NotBlank String text) {}
