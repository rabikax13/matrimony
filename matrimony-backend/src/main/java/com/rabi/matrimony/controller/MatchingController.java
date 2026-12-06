package com.rabi.matrimony.controller;

import com.rabi.matrimony.dto.response.MatchingDashboard;
import com.rabi.matrimony.dto.request.MatchingSettingsRequest;
import com.rabi.matrimony.dto.request.SaveProfileSearchRequest;
import com.rabi.matrimony.service.MatchingService;
import jakarta.validation.Valid;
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

import java.util.UUID;

@RestController
public class MatchingController {
    public static final String PATH = "/api/matching";
    private final MatchingService matching;

    MatchingController(MatchingService matching) {
        this.matching = matching;
    }

    @GetMapping(PATH)
    ResponseEntity<MatchingDashboard> dashboard() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(matching.dashboard());
    }

    @PutMapping(PATH + "/settings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void settings(@Valid @RequestBody MatchingSettingsRequest settings) {
        matching.saveSettings(settings);
    }

    @PutMapping(PATH + "/shortlist/{profileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void shortlist(@PathVariable UUID profileId) {
        matching.shortlist(profileId);
    }

    @DeleteMapping(PATH + "/shortlist/{profileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeShortlist(@PathVariable UUID profileId) {
        matching.removeShortlist(profileId);
    }

    @PostMapping(PATH + "/searches")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saveSearch(@Valid @RequestBody SaveProfileSearchRequest request) {
        matching.saveSearch(request.name(), request.filters());
    }

    @DeleteMapping(PATH + "/searches/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeSearch(@PathVariable UUID id) {
        matching.removeSearch(id);
    }
}
