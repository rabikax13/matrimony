package com.rabi.matrimony.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

public record PhotoResponse(UUID id, String contentType, String approvalStatus, OffsetDateTime uploadedAt) {
}
