package com.rabi.matrimony.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ProfileVisit(UUID profileId, String fullName, String city, OffsetDateTime viewedAt) {}
