package com.rabi.matrimony.controller;


import com.rabi.matrimony.constants.ReportStatus;

import com.rabi.matrimony.dto.response.MemberReport;

import com.rabi.matrimony.service.AdminReportService;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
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
    ResponseEntity<List<MemberReport>> queue(
            @RequestParam(defaultValue = "OPEN") ReportStatus status) {
        return privateResponse(reports.queue(status));
    }

    @GetMapping(QUEUE + "/{id}")
    ResponseEntity<MemberReport> detail(@PathVariable UUID id) {
        return privateResponse(reports.detail(id));
    }

    @PatchMapping(QUEUE + "/{id}")
    ResponseEntity<MemberReport> review(@PathVariable UUID id) {
        return privateResponse(reports.review(id));
    }

    private static <T> ResponseEntity<T> privateResponse(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
