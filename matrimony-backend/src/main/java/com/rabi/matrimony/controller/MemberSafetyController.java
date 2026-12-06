package com.rabi.matrimony.controller;

import com.rabi.matrimony.constants.MemberReportReason;
import com.rabi.matrimony.dto.request.BlockMemberRequest;
import com.rabi.matrimony.dto.request.ReportMemberRequest;
import com.rabi.matrimony.service.MemberSafetyService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MemberSafetyController {

    public static final String BLOCKS = "/api/blocks";
    public static final String REPORTS = "/api/reports";

    private final MemberSafetyService safety;

    MemberSafetyController(MemberSafetyService safety) {
        this.safety = safety;
    }

    @PostMapping(BLOCKS)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void block(@Valid @RequestBody BlockMemberRequest request) {
        safety.block(request.profileId());
    }

    @PostMapping(REPORTS)
    @ResponseStatus(HttpStatus.CREATED)
    void report(@Valid @RequestBody ReportMemberRequest request) {
        safety.report(request.profileId(), request.reason(), request.description());
    }
}
