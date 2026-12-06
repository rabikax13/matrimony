package com.rabi.matrimony.controller;


import com.rabi.matrimony.dto.response.BillingResponse;

import com.rabi.matrimony.dto.response.OrderResponse;

import com.rabi.matrimony.dto.request.TestPaymentRequest;

import com.rabi.matrimony.dto.request.PurchaseRequest;

import com.rabi.matrimony.service.BillingDocuments;
import com.rabi.matrimony.service.BillingService;
import com.rabi.matrimony.constants.PlaceOfSupply;
import com.rabi.matrimony.service.MatchingService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import java.util.stream.Collectors;

@RestController
public class BillingController {
    public static final String PATH = "/api/billing";
    private static final String ORDER = PATH + "/orders/{id}";
    private final BillingService billing;
    private final MatchingService matching;

    BillingController(BillingService billing, MatchingService matching) {
        this.billing = billing;
        this.matching = matching;
    }

    @GetMapping(PATH)
    ResponseEntity<BillingResponse> dashboard() {
        return privateResponse(billing.dashboard());
    }

    @PostMapping(PATH + "/orders")
    ResponseEntity<OrderResponse> create(@Valid @RequestBody PurchaseRequest purchase) {
        return privateResponse(billing.create(purchase.placeOfSupply()));
    }

    @PostMapping(ORDER + "/checkout")
    ResponseEntity<OrderResponse> checkout(@PathVariable UUID id) {
        return privateResponse(billing.checkout(id));
    }

    @PostMapping(ORDER + "/test-payment")
    ResponseEntity<OrderResponse> testPayment(@PathVariable UUID id,
                                                         @Valid @RequestBody TestPaymentRequest payment) {
        return privateResponse(billing.demoPayment(id, payment.success()));
    }

    @PostMapping(ORDER + "/refresh")
    ResponseEntity<OrderResponse> refresh(@PathVariable UUID id) {
        return privateResponse(billing.refresh(id));
    }

    @PostMapping(ORDER + "/refund")
    ResponseEntity<OrderResponse> refund(@PathVariable UUID id) {
        return privateResponse(billing.refund(id));
    }

    @GetMapping(ORDER + "/invoice")
    ResponseEntity<String> invoice(@PathVariable UUID id) {
        return document(id, false);
    }

    @GetMapping(ORDER + "/credit-note")
    ResponseEntity<String> creditNote(@PathVariable UUID id) {
        return document(id, true);
    }

    @GetMapping(PATH + "/shortlist.csv")
    public ResponseEntity<String> exportShortlist() {
        String lines = matching.shortlistForExport().stream()
                .map(profile -> csvCell(profile.fullName()) + "," + csvCell(profile.city()) + "," + csvCell(profile.savedAt().toString()))
                .collect(Collectors.joining("\r\n", "Profile name,City,Saved at\r\n", "\r\n"));
        return download("shortlist.csv", MediaType.parseMediaType("text/csv;charset=UTF-8"), lines);
    }

    private ResponseEntity<String> document(UUID id, boolean credit) {
        var order = billing.invoice(id, credit);
        return download(BillingDocuments.number(order, credit) + ".html",
                MediaType.parseMediaType("text/html;charset=UTF-8"), BillingDocuments.invoice(order, credit));
    }

    private static String csvCell(String value) {
        String trimmed = value.stripLeading();
        if (value.startsWith("\t") || value.startsWith("\r") || value.startsWith("\n")
                || !trimmed.isEmpty() && "=+-@".indexOf(trimmed.charAt(0)) >= 0) {
            value = "'" + value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static ResponseEntity<String> download(String name, MediaType type, String data) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"").body(data);
    }

    private static <T> ResponseEntity<T> privateResponse(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }




}
