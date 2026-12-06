package com.rabi.matrimony.dto.request;

import jakarta.validation.constraints.NotNull;

public record TestPaymentRequest(@NotNull Boolean success) {}
