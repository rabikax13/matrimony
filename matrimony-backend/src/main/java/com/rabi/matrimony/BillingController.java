package com.rabi.matrimony;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
class BillingController {
    static final String PATH = "/api/billing";
    private static final String ORDER = PATH + "/orders/{id}";
    private final BillingService billing;
    private final MatchingService matching;

    BillingController(BillingService billing, MatchingService matching) {
        this.billing = billing;
        this.matching = matching;
    }

    @GetMapping(PATH)
    ResponseEntity<BillingService.Dashboard> dashboard(Principal member) {
        return privateResponse(billing.dashboard(account(member)));
    }

    @PostMapping(PATH + "/orders")
    ResponseEntity<BillingService.OrderView> create(Principal member, @Valid @RequestBody Purchase purchase) {
        return privateResponse(billing.create(account(member), purchase.placeOfSupply()));
    }

    @PostMapping(ORDER + "/checkout")
    ResponseEntity<BillingService.OrderView> checkout(Principal member, @PathVariable UUID id) {
        return privateResponse(billing.checkout(account(member), id));
    }

    @PostMapping(ORDER + "/test-payment")
    ResponseEntity<BillingService.OrderView> testPayment(Principal member, @PathVariable UUID id,
                                                         @Valid @RequestBody TestPayment payment) {
        return privateResponse(billing.demoPayment(account(member), id, payment.success()));
    }

    @PostMapping(ORDER + "/refresh")
    ResponseEntity<BillingService.OrderView> refresh(Principal member, @PathVariable UUID id) {
        return privateResponse(billing.refresh(account(member), id));
    }

    @PostMapping(ORDER + "/refund")
    ResponseEntity<BillingService.OrderView> refund(Principal member, @PathVariable UUID id) {
        return privateResponse(billing.refund(account(member), id));
    }

    @GetMapping(ORDER + "/invoice")
    ResponseEntity<String> invoice(Principal member, @PathVariable UUID id) {
        return document(member, id, false);
    }

    @GetMapping(ORDER + "/credit-note")
    ResponseEntity<String> creditNote(Principal member, @PathVariable UUID id) {
        return document(member, id, true);
    }

    @GetMapping(PATH + "/shortlist.csv")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<String> exportShortlist(Principal member) {
        UUID account = account(member);
        if (!billing.hasPlus(account)) {
            throw new TrustFailure(HttpStatus.FORBIDDEN, "PLUS_REQUIRED", "Shortlist export requires active Plus access.");
        }
        String lines = matching.shortlistForExport(account).stream()
                .map(profile -> csvCell(profile.fullName()) + "," + csvCell(profile.city()) + "," + csvCell(profile.savedAt().toString()))
                .collect(Collectors.joining("\r\n", "Profile name,City,Saved at\r\n", "\r\n"));
        return download("shortlist.csv", MediaType.parseMediaType("text/csv;charset=UTF-8"), lines);
    }

    private ResponseEntity<String> document(Principal member, UUID id, boolean credit) {
        var order = billing.invoice(account(member), id, credit);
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

    private static UUID account(Principal member) {
        return UUID.fromString(member.getName());
    }

    record Purchase(@NotNull BillingService.Place placeOfSupply) {}
    record TestPayment(@NotNull Boolean success) {}
}
