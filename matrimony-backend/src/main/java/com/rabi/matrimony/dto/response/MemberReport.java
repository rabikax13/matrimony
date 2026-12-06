package com.rabi.matrimony.dto.response;

import com.rabi.matrimony.constants.MemberReportReason;
import com.rabi.matrimony.constants.ReportStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

public record MemberReport(UUID id, UUID reporterProfileId, String reporterName, UUID reportedProfileId,
                           String reportedName, MemberReportReason reason, String description, ReportStatus status,
                           OffsetDateTime createdAt, OffsetDateTime reviewedAt, UUID reviewedBy) {}
