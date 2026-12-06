package com.rabi.matrimony.dto.response;

import java.util.UUID;

public record ChatRoom(UUID id, UUID myProfileId, UUID otherProfileId, String otherName, boolean yourPlus, boolean chatAvailable) {}
