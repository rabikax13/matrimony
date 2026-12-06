package com.rabi.matrimony.dto.response;

import com.rabi.matrimony.constants.InterestStatus;
import java.util.UUID;

public record InterestLink(UUID id, InterestStatus status, boolean outgoing) {}
