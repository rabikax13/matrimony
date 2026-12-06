package com.rabi.matrimony.dto.response;

import java.util.UUID;

public record PhotoReview(UUID id, UUID profileId, String fullName, String previewUrl, boolean duplicatePhoto) {}
