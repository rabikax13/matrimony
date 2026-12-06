package com.rabi.matrimony.controller;


import com.rabi.matrimony.dto.request.PartnerPreferencesRequest;
import com.rabi.matrimony.dto.response.PartnerPreferencesResponse;
import com.rabi.matrimony.service.PreferencesService;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class PreferencesController {

    public static final String PATH = "/api/preferences/me";

    private final PreferencesService preferences;

    PreferencesController(PreferencesService preferences) {
        this.preferences = preferences;
    }

    @GetMapping(PATH)
    PartnerPreferencesResponse get() {
        return preferences.get();
    }

    @PutMapping(PATH)
    PartnerPreferencesResponse save(@Valid @RequestBody PartnerPreferencesRequest request) {
        return preferences.save(request);
    }
}
