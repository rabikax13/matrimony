package com.rabi.matrimony;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

@RestController
class MatchingController {
    static final String PATH = "/api/matching";
    private final MatchingService matching;

    MatchingController(MatchingService matching) {
        this.matching = matching;
    }

    @GetMapping(PATH)
    ResponseEntity<MatchingService.Dashboard> dashboard(Principal member) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(matching.dashboard(id(member)));
    }

    @PutMapping(PATH + "/settings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void settings(Principal member, @Valid @RequestBody MatchingService.Settings settings) {
        matching.saveSettings(id(member), settings);
    }

    @PutMapping(PATH + "/shortlist/{profileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void shortlist(Principal member, @PathVariable UUID profileId) {
        matching.shortlist(id(member), profileId);
    }

    @DeleteMapping(PATH + "/shortlist/{profileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeShortlist(Principal member, @PathVariable UUID profileId) {
        matching.removeShortlist(id(member), profileId);
    }

    @PostMapping(PATH + "/searches")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saveSearch(Principal member, @Valid @RequestBody SaveSearch request) {
        matching.saveSearch(id(member), request.name(), request.filters());
    }

    @DeleteMapping(PATH + "/searches/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeSearch(Principal member, @PathVariable UUID id) {
        matching.removeSearch(id(member), id);
    }

    private static UUID id(Principal member) {
        return UUID.fromString(member.getName());
    }

    record SaveSearch(@NotBlank @Size(max = 80) String name, @NotNull @Valid ProfileSearchRequest filters) {}
}
