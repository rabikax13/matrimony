package com.rabi.matrimony.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

public record AdminAuditEntry(long id, UUID adminAccountId, String action, UUID targetId, String reason, OffsetDateTime createdAt) {}
