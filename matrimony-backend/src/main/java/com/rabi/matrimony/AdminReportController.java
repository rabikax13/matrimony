package com.rabi.matrimony;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
class AdminReportController {

    private static final String QUEUE = "/api/admin/reports";

    private final AdminReportService reports;

    AdminReportController(AdminReportService reports) {
        this.reports = reports;
    }

    @GetMapping(QUEUE)
    ResponseEntity<List<AdminReportService.Report>> queue(Authentication authentication,
            @RequestParam(defaultValue = "OPEN") AdminReportService.Status status) {
        return privateResponse(reports.queue(UUID.fromString(authentication.getName()), status));
    }

    @GetMapping(QUEUE + "/{id}")
    ResponseEntity<AdminReportService.Report> detail(Authentication authentication, @PathVariable UUID id) {
        return privateResponse(reports.detail(UUID.fromString(authentication.getName()), id));
    }

    @PatchMapping(QUEUE + "/{id}")
    ResponseEntity<AdminReportService.Report> review(Authentication authentication, @PathVariable UUID id) {
        return privateResponse(reports.review(UUID.fromString(authentication.getName()), id));
    }

    private static <T> ResponseEntity<T> privateResponse(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
