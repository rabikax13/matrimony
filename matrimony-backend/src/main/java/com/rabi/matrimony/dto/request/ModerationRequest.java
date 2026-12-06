package com.rabi.matrimony.dto.request;

import com.rabi.matrimony.constants.ReviewDecision;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ModerationRequest(@NotNull ReviewDecision status, @Size(max = 500) String reason,
                                Boolean photoChecksConfirmed) {}
