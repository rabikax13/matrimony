package com.rabi.matrimony.controller;

import com.rabi.matrimony.dto.response.ContactSharingResponse;
import com.rabi.matrimony.dto.response.SharedEmail;
import com.rabi.matrimony.dto.response.SharedNumber;

import com.rabi.matrimony.constants.ContactChannel;

import com.rabi.matrimony.service.ContactSharingService;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class ContactSharingController {
    public static final String PATH = "/api/profiles/{profileId}/contact-sharing";
    public static final String EMAIL_PATH = PATH + "/email";
    private final ContactSharingService sharing;

    ContactSharingController(ContactSharingService sharing) {
        this.sharing = sharing;
    }

    @GetMapping(PATH)
    ResponseEntity<ContactSharingResponse> state(@PathVariable UUID profileId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(sharing.state(profileId));
    }

    @PutMapping(PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void agree(@PathVariable UUID profileId) {
        sharing.agree(profileId, ContactChannel.PHONE);
    }

    @DeleteMapping(PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdraw(@PathVariable UUID profileId) {
        sharing.withdraw(profileId, ContactChannel.PHONE);
    }

    @GetMapping(PATH + "/number")
    ResponseEntity<SharedNumber> number(@PathVariable UUID profileId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new SharedNumber(sharing.reveal(profileId, ContactChannel.PHONE)));
    }

    @PutMapping(EMAIL_PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void agreeEmail(@PathVariable UUID profileId) {
        sharing.agree(profileId, ContactChannel.EMAIL);
    }

    @DeleteMapping(EMAIL_PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdrawEmail(@PathVariable UUID profileId) {
        sharing.withdraw(profileId, ContactChannel.EMAIL);
    }

    @GetMapping(EMAIL_PATH)
    ResponseEntity<SharedEmail> email(@PathVariable UUID profileId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new SharedEmail(sharing.reveal(profileId, ContactChannel.EMAIL)));
    }


}
