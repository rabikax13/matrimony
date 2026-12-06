package com.rabi.matrimony.dto.request;

import com.rabi.matrimony.constants.MemberReportReason;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record ReportMemberRequest(
        @NotNull UUID profileId,
        @NotNull MemberReportReason reason,
        @Size(max = 1000) String description
) {}
