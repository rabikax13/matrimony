package com.rabi.matrimony.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

public record SavedProfile(UUID profileId, String fullName, String city, OffsetDateTime savedAt) {}
