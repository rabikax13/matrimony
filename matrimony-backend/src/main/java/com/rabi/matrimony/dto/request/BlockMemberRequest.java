package com.rabi.matrimony.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record BlockMemberRequest(@NotNull UUID profileId) {}
