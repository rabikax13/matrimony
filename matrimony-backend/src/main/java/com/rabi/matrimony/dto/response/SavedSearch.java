package com.rabi.matrimony.dto.response;

import com.rabi.matrimony.dto.request.ProfileSearchRequest;
import java.time.OffsetDateTime;
import java.util.UUID;

public record SavedSearch(UUID id, String name, ProfileSearchRequest filters, OffsetDateTime savedAt) {}
