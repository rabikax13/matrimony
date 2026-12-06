package com.rabi.matrimony.dto.response;

import com.rabi.matrimony.constants.AccountRole;

import java.util.UUID;

public record AccountSessionResponse(UUID accountId, AccountRole role, boolean phoneVerificationRequired) {}
