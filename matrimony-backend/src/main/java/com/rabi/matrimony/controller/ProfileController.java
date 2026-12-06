package com.rabi.matrimony.controller;


import com.rabi.matrimony.dto.request.ProfileRequest;
import com.rabi.matrimony.dto.response.ProfileResponse;
import com.rabi.matrimony.service.AdminModeration;
import com.rabi.matrimony.service.ProfileService;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.net.URI;
import java.util.UUID;

@RestController
public class ProfileController {

    public static final String PROFILE_PATH = "/api/profiles/me";
    public static final String SUBMIT_PATH = PROFILE_PATH + "/submit";
    public static final String CONFIRM_REVIEW_PATH = PROFILE_PATH + "/confirm-review";

    private final ProfileService profiles;
    private final AdminModeration moderation;

    ProfileController(ProfileService profiles, AdminModeration moderation) {
        this.profiles = profiles;
        this.moderation = moderation;
    }

    @PostMapping(SUBMIT_PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void submit() {
        moderation.submit();
    }

    @PostMapping(CONFIRM_REVIEW_PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void confirmReview() {
        profiles.confirmReview();
    }

    @GetMapping(PROFILE_PATH)
    ProfileResponse get() {
        return profiles.get();
    }

    @PostMapping(PROFILE_PATH)
    ResponseEntity<ProfileResponse> create(@Valid @RequestBody ProfileRequest request) {
        var profile = profiles.create(request);
        return ResponseEntity.created(URI.create(PROFILE_PATH)).body(profile);
    }

    @PutMapping(PROFILE_PATH)
    ProfileResponse update(@Valid @RequestBody ProfileRequest request) {
        return profiles.update(request);
    }
}
