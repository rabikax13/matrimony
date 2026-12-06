package com.rabi.matrimony.dto.response;

import java.util.List;
import java.util.UUID;

public record ChatHistory(ChatRoom room, List<ChatMessage> messages, UUID nextBefore) {}
