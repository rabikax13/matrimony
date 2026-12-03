package com.rabi.matrimony;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.net.URI;
import java.util.UUID;

@RestController
class ProfileController {

    static final String PROFILE_PATH = "/api/profiles/me";
    static final String SUBMIT_PATH = PROFILE_PATH + "/submit";
    static final String CONFIRM_REVIEW_PATH = PROFILE_PATH + "/confirm-review";

    private final ProfileService profiles;
    private final AdminModeration moderation;

    ProfileController(ProfileService profiles, AdminModeration moderation) {
        this.profiles = profiles;
        this.moderation = moderation;
    }

    @PostMapping(SUBMIT_PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void submit(Authentication authentication) {
        moderation.submit(UUID.fromString(authentication.getName()));
    }

    @PostMapping(CONFIRM_REVIEW_PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void confirmReview(Authentication authentication) {
        profiles.confirmReview(UUID.fromString(authentication.getName()));
    }

    @GetMapping(PROFILE_PATH)
    ProfileResponse get(Authentication authentication) {
        return profiles.get(UUID.fromString(authentication.getName()));
    }

    @PostMapping(PROFILE_PATH)
    ResponseEntity<ProfileResponse> create(Authentication authentication, @Valid @RequestBody ProfileRequest request) {
        var profile = profiles.create(UUID.fromString(authentication.getName()), request);
        return ResponseEntity.created(URI.create(PROFILE_PATH)).body(profile);
    }

    @PutMapping(PROFILE_PATH)
    ProfileResponse update(Authentication authentication, @Valid @RequestBody ProfileRequest request) {
        return profiles.update(UUID.fromString(authentication.getName()), request);
    }
}
