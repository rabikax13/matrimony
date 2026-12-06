package com.rabi.matrimony.controller;

import com.rabi.matrimony.dto.response.InterestView;
import com.rabi.matrimony.dto.response.InterestLink;
import com.rabi.matrimony.constants.InterestDirection;
import com.rabi.matrimony.dto.request.RespondToInterestRequest;
import com.rabi.matrimony.dto.request.SendInterestRequest;
import com.rabi.matrimony.service.InterestService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
public class InterestController {

    public static final String PATH = "/api/interests";

    private final InterestService interests;

    InterestController(InterestService interests) {
        this.interests = interests;
    }

    @PostMapping(PATH)
    @ResponseStatus(HttpStatus.CREATED)
    InterestLink send(@Valid @RequestBody SendInterestRequest request) {
        return interests.send(request.profileId());
    }

    @GetMapping(PATH + "/received")
    ResponseEntity<List<InterestView>> received() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(interests.list(InterestDirection.RECEIVED));
    }

    @GetMapping(PATH + "/sent")
    ResponseEntity<List<InterestView>> sent() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(interests.list(InterestDirection.SENT));
    }

    @PatchMapping(PATH + "/{id}")
    InterestLink respond(@PathVariable UUID id,
                                          @Valid @RequestBody RespondToInterestRequest request) {
        return interests.respond(id, request.status());
    }
}
