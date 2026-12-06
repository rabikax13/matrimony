package com.rabi.matrimony.controller;


import com.rabi.matrimony.constants.DiscoveryAction;

import com.rabi.matrimony.dto.request.ProfileSearchRequest;
import com.rabi.matrimony.dto.response.ProfileSearchResponse;
import com.rabi.matrimony.dto.response.ProfileDetail;
import com.rabi.matrimony.service.DiscoveryRateLimiter;
import com.rabi.matrimony.service.ProfileSearchService;

import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class ProfileSearchController {

    public static final String PATH = "/api/search";
    public static final String DETAIL_PATH = "/api/profiles/{profileId}";

    private final ProfileSearchService search;
    private final DiscoveryRateLimiter limits;

    ProfileSearchController(ProfileSearchService search, DiscoveryRateLimiter limits) {
        this.search = search;
        this.limits = limits;
    }

    @GetMapping(PATH)
    ResponseEntity<ProfileSearchResponse> search(@Valid @ModelAttribute @ParameterObject ProfileSearchRequest request) {
        limits.consume(DiscoveryAction.SEARCH);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(search.find(request));
    }

    @GetMapping(DETAIL_PATH)
    ResponseEntity<ProfileDetail> detail(@PathVariable UUID profileId) {
        limits.consume(DiscoveryAction.PROFILE_VIEW);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(search.detail(profileId));
    }
}
