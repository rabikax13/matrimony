package com.rabi.matrimony.dto.request;

import com.rabi.matrimony.constants.InterestDecision;
import jakarta.validation.constraints.NotNull;

public record RespondToInterestRequest(@NotNull InterestDecision status) {}
