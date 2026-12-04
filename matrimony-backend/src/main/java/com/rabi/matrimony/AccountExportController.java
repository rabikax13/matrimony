package com.rabi.matrimony;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.security.Principal;
import java.util.UUID;

@RestController
class AccountExportController {

    static final String PATH = "/api/account/me/export";
    private final AccountExportService exports;

    AccountExportController(AccountExportService exports) {
        this.exports = exports;
    }

    @GetMapping(PATH)
    ResponseEntity<StreamingResponseBody> download(Principal user) {
        var snapshot = exports.snapshot(UUID.fromString(user.getName()));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType("application/zip"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("matrimony-data.zip").build().toString())
                .body(output -> exports.write(snapshot, output));
    }
}
