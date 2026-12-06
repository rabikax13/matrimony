package com.rabi.matrimony.controller;

import com.rabi.matrimony.dto.request.AccountErasureRequest;
import com.rabi.matrimony.security.AccountErasureFlow;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AccountErasureController {

    public static final String PATH = "/api/account/me";

    private final AccountErasureFlow erasure;

    AccountErasureController(AccountErasureFlow erasure) {
        this.erasure = erasure;
    }

    @DeleteMapping(PATH)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void erase(@Valid @RequestBody AccountErasureRequest confirmation,
               HttpServletRequest request, HttpServletResponse response) {
        erasure.eraseCurrentAccount(request, response);
    }
}
