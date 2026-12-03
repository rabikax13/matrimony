package com.rabi.matrimony;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
class InterestController {

    static final String PATH = "/api/interests";

    private final InterestService interests;

    InterestController(InterestService interests) {
        this.interests = interests;
    }

    @PostMapping(PATH)
    @ResponseStatus(HttpStatus.CREATED)
    InterestService.InterestLink send(Authentication authentication, @Valid @RequestBody Send request) {
        return interests.send(UUID.fromString(authentication.getName()), request.profileId());
    }

    @GetMapping(PATH + "/received")
    ResponseEntity<List<InterestService.InterestView>> received(Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(interests.list(UUID.fromString(authentication.getName()), InterestService.Direction.RECEIVED));
    }

    @GetMapping(PATH + "/sent")
    ResponseEntity<List<InterestService.InterestView>> sent(Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(interests.list(UUID.fromString(authentication.getName()), InterestService.Direction.SENT));
    }

    @PatchMapping(PATH + "/{id}")
    InterestService.InterestLink respond(Authentication authentication, @PathVariable UUID id,
                                          @Valid @RequestBody Respond request) {
        return interests.respond(UUID.fromString(authentication.getName()), id, request.status());
    }

    record Send(@NotNull UUID profileId) {}
    record Respond(@NotNull InterestService.Decision status) {}
}
