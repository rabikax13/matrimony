package com.rabi.matrimony;

import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
class PreferencesController {

    static final String PATH = "/api/preferences/me";

    private final PreferencesService preferences;

    PreferencesController(PreferencesService preferences) {
        this.preferences = preferences;
    }

    @GetMapping(PATH)
    PartnerPreferences get(Authentication authentication) {
        return preferences.get(UUID.fromString(authentication.getName()));
    }

    @PutMapping(PATH)
    PartnerPreferences save(Authentication authentication, @Valid @RequestBody PartnerPreferences request) {
        return preferences.save(UUID.fromString(authentication.getName()), request);
    }
}
