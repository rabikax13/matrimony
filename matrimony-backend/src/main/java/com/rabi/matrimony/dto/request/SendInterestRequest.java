package com.rabi.matrimony.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record SendInterestRequest(@NotNull UUID profileId) {}
