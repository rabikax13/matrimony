package com.rabi.matrimony;

import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
class ProfileSearchController {

    static final String PATH = "/api/search";
    static final String DETAIL_PATH = "/api/profiles/{profileId}";

    private final ProfileSearchService search;
    private final DiscoveryRateLimiter limits;

    ProfileSearchController(ProfileSearchService search, DiscoveryRateLimiter limits) {
        this.search = search;
        this.limits = limits;
    }

    @GetMapping(PATH)
    ResponseEntity<ProfileSearchResponse> search(Authentication authentication, @Valid @ModelAttribute ProfileSearchRequest request) {
        UUID accountId = UUID.fromString(authentication.getName());
        limits.consume(accountId, DiscoveryRateLimiter.Action.SEARCH);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(search.find(accountId, request));
    }

    @GetMapping(DETAIL_PATH)
    ResponseEntity<ProfileSearchService.ProfileDetail> detail(Authentication authentication, @PathVariable UUID profileId) {
        UUID accountId = UUID.fromString(authentication.getName());
        limits.consume(accountId, DiscoveryRateLimiter.Action.PROFILE_VIEW);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(search.detail(accountId, profileId));
    }
}
