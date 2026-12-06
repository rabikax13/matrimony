package com.rabi.matrimony.controller;

import com.rabi.matrimony.dto.response.ContactNumberStatus;
import com.rabi.matrimony.dto.request.ContactNumberRequest;
import com.rabi.matrimony.service.ContactNumberService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ContactNumberController {

    public static final String PATH = "/api/account/me/contact-number";

    private final ContactNumberService contactNumbers;

    ContactNumberController(ContactNumberService contactNumbers) {
        this.contactNumbers = contactNumbers;
    }

    @GetMapping(PATH)
    ContactNumberStatus status() {
        return new ContactNumberStatus(contactNumbers.hasNumber());
    }

    @PutMapping(PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void save(@Valid @RequestBody ContactNumberRequest request) {
        contactNumbers.save(request.contactNumber());
    }

}
