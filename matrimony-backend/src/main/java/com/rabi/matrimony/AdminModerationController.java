package com.rabi.matrimony;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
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
    List<AdminModeration.PhotoReview> pendingPhotos(Authentication authentication) {
        return moderation.photos(account(authentication));
    }

    @GetMapping("/api/admin/profiles/pending")
    List<AdminModeration.ProfileReview> pendingProfiles(Authentication authentication) {
        return moderation.profiles(account(authentication));
    }

    @PatchMapping("/api/admin/photos/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void decidePhoto(Authentication authentication, @PathVariable UUID id,
                     @Valid @RequestBody AdminModeration.Decision request) {
        moderation.decidePhoto(account(authentication), id, request);
    }

    @PatchMapping("/api/admin/profiles/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void decideProfile(Authentication authentication, @PathVariable UUID id,
                        @Valid @RequestBody AdminModeration.Decision request) {
        moderation.decideProfile(account(authentication), id, request);
    }

    @GetMapping("/api/admin/audit")
    List<AdminAudit.Entry> audit(Authentication authentication) {
        return audit.recent(account(authentication));
    }

    private UUID account(Authentication authentication) {
        return UUID.fromString(authentication.getName());
    }
}
