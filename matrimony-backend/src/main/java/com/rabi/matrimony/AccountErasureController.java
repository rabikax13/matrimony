package com.rabi.matrimony;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
class AccountErasureController {

    static final String PATH = "/api/account/me";

    private final AccountErasureService erasure;
    private final AccountSessionService sessions;

    AccountErasureController(AccountErasureService erasure, AccountSessionService sessions) {
        this.erasure = erasure;
        this.sessions = sessions;
    }

    @DeleteMapping(PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void erase(Authentication authentication, @Valid @RequestBody Confirmation confirmation, HttpServletRequest request) {
        erasure.erase(UUID.fromString(authentication.getName()));
        sessions.clear(request);
    }

    record Confirmation(@NotNull @Pattern(regexp = "DELETE", message = "Type DELETE to confirm.") String confirmation) {}
}
