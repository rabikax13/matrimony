package com.rabi.matrimony.dto.response;

import com.rabi.matrimony.constants.InterestStatus;
import java.time.OffsetDateTime;
import java.util.UUID;

public record InterestView(UUID id, UUID profileId, String fullName, String city, InterestStatus status,
                    OffsetDateTime createdAt, OffsetDateTime respondedAt) {}
