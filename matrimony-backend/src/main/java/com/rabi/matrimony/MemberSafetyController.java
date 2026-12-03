package com.rabi.matrimony;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
class MemberSafetyController {

    static final String BLOCKS = "/api/blocks";
    static final String REPORTS = "/api/reports";

    private final MemberSafetyService safety;

    MemberSafetyController(MemberSafetyService safety) {
        this.safety = safety;
    }

    @PostMapping(BLOCKS)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void block(Authentication authentication, @Valid @RequestBody BlockRequest request) {
        safety.block(UUID.fromString(authentication.getName()), request.profileId());
    }

    @PostMapping(REPORTS)
    @ResponseStatus(HttpStatus.CREATED)
    void report(Authentication authentication, @Valid @RequestBody ReportRequest request) {
        safety.report(UUID.fromString(authentication.getName()), request.profileId(), request.reason(), request.description());
    }

    record BlockRequest(@NotNull UUID profileId) {}
    record ReportRequest(@NotNull UUID profileId, @NotNull MemberSafetyService.Reason reason,
                         @Size(max = 1000) String description) {}
}
