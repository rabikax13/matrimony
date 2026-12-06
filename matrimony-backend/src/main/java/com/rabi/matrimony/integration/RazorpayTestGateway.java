package com.rabi.matrimony.integration;

import com.rabi.matrimony.exception.TrustFailure;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

@Component
public class RazorpayTestGateway {

    private static final String API = "https://api.razorpay.com/v1/";
    private final HttpClient http;
    private final JsonMapper json;
    private final String authorization;

    @Autowired
    RazorpayTestGateway(JsonMapper json, @Value("${app.payments.razorpay-key-id:}") String key,
                        @Value("${app.payments.razorpay-key-secret:}") String secret) {
        this(json, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(), key, secret);
    }

    RazorpayTestGateway(JsonMapper json, HttpClient http, String key, String secret) {
        this.json = json;
        this.http = http;
        authorization = key.matches("rzp_test_[A-Za-z0-9]+") && !secret.isBlank() ? "Basic "
                + Base64.getEncoder().encodeToString((key + ":" + secret).getBytes(StandardCharsets.UTF_8)) : "";
    }

    public boolean available() {
        return !authorization.isEmpty();
    }

    public Link checkout(UUID order, int total, OffsetDateTime expires) {
        // A retry after a network failure recovers the original link by its unique reference.
        var links = get("payment_links?reference_id=" + order).path("payment_links");
        if (!links.isArray() || links.size() > 1) throw unavailable();
        if (links.isEmpty() && expires.isBefore(OffsetDateTime.now().plusMinutes(16))) return null;
        var link = links.isEmpty() ? send("payment_links", Map.of(
                "amount", total, "currency", "INR", "accept_partial", false,
                "description", "Matrimony Plus (30 days) - Test Mode",
                "reference_id", order.toString(), "expire_by", expires.toEpochSecond(),
                "notify", Map.of("sms", false, "email", false), "reminder_enable", false), null) : links.get(0);
        validateLink(link, order, total);
        return new Link(id(link.path("id").asString(), "plink_"), checkoutUrl(link.path("short_url").asString()));
    }

    public Capture checkOrder(String linkId, UUID order, int total) {
        var link = get("payment_links/" + id(linkId, "plink_"));
        validateLink(link, order, total);
        if (!linkId.equals(link.path("id").asString())) throw unavailable();
        String state = link.path("status").asString();
        if ("expired".equals(state) || "cancelled".equals(state)) return new Capture(true, null);
        if (!"paid".equals(state)) return new Capture(false, null);
        if (total != link.path("amount_paid").asInt(-1)) throw unavailable();
        String providerOrder = id(link.path("order_id").asString(), "order_");
        for (var listed : link.path("payments")) {
            if (listed.path("amount").asInt(-1) != total) continue;
            String payment = id(listed.path("payment_id").asString(), "pay_");
            var entry = get("payments/" + payment);
            if (payment.equals(entry.path("id").asString()) && providerOrder.equals(entry.path("order_id").asString())
                    && "INR".equals(entry.path("currency").asString()) && total == entry.path("amount").asInt(-1)
                    && entry.path("captured").asBoolean(false)) {
                return new Capture(false, payment);
            }
        }
        return new Capture(false, null);
    }

    public Refund requestRefund(String payment, int amount, String key) {
        String paymentId = id(payment, "pay_");
        var result = send("payments/" + paymentId + "/refund",
                Map.of("amount", amount, "speed", "normal", "receipt", key), key);
        return refund(result, payment, amount);
    }

    public Refund checkRefund(String refundId, String payment, int total) {
        String verifiedId = id(refundId, "rfnd_");
        var result = get("refunds/" + verifiedId);
        if (!verifiedId.equals(result.path("id").asString())) throw unavailable();
        return refund(result, payment, total);
    }

    public Refund findProcessedRefund(String payment, int total) {
        var list = get("payments/" + id(payment, "pay_") + "/refunds?count=100").path("items");
        if (!list.isArray()) throw unavailable();
        for (var result : list) {
            if (total == result.path("amount").asInt(-1) && "processed".equals(result.path("status").asString())) {
                return refund(result, payment, total);
            }
        }
        return null;
    }

    private Refund refund(JsonNode result, String payment, int total) {
        if (!payment.equals(result.path("payment_id").asString()) || !"INR".equals(result.path("currency").asString())
                || total != result.path("amount").asInt(-1)) throw unavailable();
        String status = result.path("status").asString();
        if (!java.util.Set.of("processed", "pending", "failed").contains(status)) throw unavailable();
        return new Refund(id(result.path("id").asString(), "rfnd_"), status);
    }

    private static void validateLink(JsonNode link, UUID order, int total) {
        if (!order.toString().equals(link.path("reference_id").asString()) || !"INR".equals(link.path("currency").asString())
                || link.path("amount").asInt(-1) != total) throw unavailable();
    }

    private JsonNode get(String path) {
        return send(path, null, null);
    }

    private JsonNode send(String path, Map<String, ?> body, String idempotencyKey) {
        if (!available()) throw unavailable();
        var request = HttpRequest.newBuilder(URI.create(API + path))
                .timeout(Duration.ofSeconds(10)).header("Authorization", authorization);
        if (body != null) request.header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (idempotencyKey != null) request.header("X-Refund-Idempotency", idempotencyKey);
        HttpResponse<String> response;
        try {
            response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IOException e) {
            throw unavailable();
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) throw unavailable();
        JsonNode result;
        try {
            result = json.readTree(response.body());
        } catch (RuntimeException e) {
            throw unavailable();
        }
        if (result == null || !result.isObject()) throw unavailable();
        return result;
    }

    private static String id(String value, String prefix) {
        if (!value.matches(prefix + "[A-Za-z0-9]{1,80}")) throw unavailable();
        return value;
    }

    private static String checkoutUrl(String raw) {
        try {
            URI uri = URI.create(raw);
            if ("https".equals(uri.getScheme()) && "rzp.io".equals(uri.getHost())
                    && uri.getUserInfo() == null && uri.getPort() == -1) return raw;
        } catch (IllegalArgumentException ignored) {
            // Reject unreadable provider links.
        }
        throw unavailable();
    }

    private static TrustFailure unavailable() {
        return new TrustFailure(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_GATEWAY_UNAVAILABLE",
                "Razorpay Test Mode could not confirm this request. Check again or retry from Plans.");
    }

    public record Link(String id, String url) {}
    public record Capture(boolean expired, String paymentId) {}
    public record Refund(String id, String status) {}
}
