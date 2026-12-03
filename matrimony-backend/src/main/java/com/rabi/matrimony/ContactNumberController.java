package com.rabi.matrimony;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
class ContactNumberController {

    static final String PATH = "/api/account/me/contact-number";

    private final ContactNumberService contactNumbers;

    ContactNumberController(ContactNumberService contactNumbers) {
        this.contactNumbers = contactNumbers;
    }

    @GetMapping(PATH)
    ContactStatus status(Authentication authentication) {
        return new ContactStatus(contactNumbers.hasNumber(UUID.fromString(authentication.getName())));
    }

    @PutMapping(PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void save(Authentication authentication, @Valid @RequestBody ContactNumberRequest request) {
        contactNumbers.save(UUID.fromString(authentication.getName()), request.contactNumber());
    }

    record ContactNumberRequest(@NotBlank @Size(max = 40) String contactNumber) {
    }

    record ContactStatus(boolean hasContactNumber) {
    }
}
