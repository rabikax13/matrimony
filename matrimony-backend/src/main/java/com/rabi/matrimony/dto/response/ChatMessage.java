package com.rabi.matrimony.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ChatMessage(UUID id, UUID senderProfileId, String text, OffsetDateTime createdAt) {}
