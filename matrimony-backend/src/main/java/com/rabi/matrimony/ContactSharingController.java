package com.rabi.matrimony;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

@RestController
class ContactSharingController {
    static final String PATH = "/api/profiles/{profileId}/contact-sharing";
    static final String EMAIL_PATH = PATH + "/email";
    private final ContactSharingService sharing;

    ContactSharingController(ContactSharingService sharing) {
        this.sharing = sharing;
    }

    @GetMapping(PATH)
    ResponseEntity<ContactSharingService.State> state(Principal member, @PathVariable UUID profileId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(sharing.state(account(member), profileId));
    }

    @PutMapping(PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void agree(Principal member, @PathVariable UUID profileId) {
        sharing.agree(account(member), profileId, ContactSharingService.Channel.PHONE);
    }

    @DeleteMapping(PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdraw(Principal member, @PathVariable UUID profileId) {
        sharing.withdraw(account(member), profileId, ContactSharingService.Channel.PHONE);
    }

    @GetMapping(PATH + "/number")
    ResponseEntity<SharedNumber> number(Principal member, @PathVariable UUID profileId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new SharedNumber(sharing.reveal(account(member), profileId, ContactSharingService.Channel.PHONE)));
    }

    @PutMapping(EMAIL_PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void agreeEmail(Principal member, @PathVariable UUID profileId) {
        sharing.agree(account(member), profileId, ContactSharingService.Channel.EMAIL);
    }

    @DeleteMapping(EMAIL_PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdrawEmail(Principal member, @PathVariable UUID profileId) {
        sharing.withdraw(account(member), profileId, ContactSharingService.Channel.EMAIL);
    }

    @GetMapping(EMAIL_PATH)
    ResponseEntity<SharedEmail> email(Principal member, @PathVariable UUID profileId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new SharedEmail(sharing.reveal(account(member), profileId, ContactSharingService.Channel.EMAIL)));
    }

    private record SharedNumber(String number) {}
    private record SharedEmail(String email) {}

    private static UUID account(Principal member) {
        return UUID.fromString(member.getName());
    }
}
