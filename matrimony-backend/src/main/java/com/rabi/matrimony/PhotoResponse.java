package com.rabi.matrimony;

import java.time.OffsetDateTime;
import java.util.UUID;

record PhotoResponse(UUID id, String contentType, String approvalStatus, OffsetDateTime uploadedAt) {
}
