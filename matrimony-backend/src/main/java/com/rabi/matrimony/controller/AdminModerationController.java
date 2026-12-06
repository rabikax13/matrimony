package com.rabi.matrimony.controller;


import com.rabi.matrimony.dto.request.ModerationRequest;

import com.rabi.matrimony.dto.response.ProfileReview;

import com.rabi.matrimony.dto.response.PhotoReview;

import com.rabi.matrimony.dto.response.AdminAuditEntry;

import com.rabi.matrimony.service.AdminAudit;
import com.rabi.matrimony.service.AdminModeration;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
class AdminModerationController {

    private final AdminModeration moderation;
    private final AdminAudit audit;

    AdminModerationController(AdminModeration moderation, AdminAudit audit) {
        this.moderation = moderation;
        this.audit = audit;
    }

    @GetMapping("/api/admin/photos/pending")
    List<PhotoReview> pendingPhotos() {
        return moderation.photos();
    }

    @GetMapping("/api/admin/profiles/pending")
    List<ProfileReview> pendingProfiles() {
        return moderation.profiles();
    }

    @PatchMapping("/api/admin/photos/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void decidePhoto(@PathVariable UUID id,
                     @Valid @RequestBody ModerationRequest request) {
        moderation.decidePhoto(id, request);
    }

    @PatchMapping("/api/admin/profiles/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void decideProfile(@PathVariable UUID id,
                        @Valid @RequestBody ModerationRequest request) {
        moderation.decideProfile(id, request);
    }

    @GetMapping("/api/admin/audit")
    List<AdminAuditEntry> audit() {
        return audit.recent();
    }

}
