package com.rabi.matrimony.integration;

import com.rabi.matrimony.exception.TrustFailure;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

@Component
public class VerificationProviders {

    private static final String TWILIO = "https://verify.twilio.com/v2/Services/";
    private static final String DIDIT = "https://verification.didit.me/v3/session/";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json;
    private final String verifyService;
    private final String twilioAuthorization;
    private final String template;
    private final String diditKey;
    private final String workflow;
    private final String frontendUrl;

    VerificationProviders(JsonMapper json,
            @Value("${app.trust.twilio-service-sid}") String verifyService,
            @Value("${app.trust.twilio-key}") String twilioKey,
            @Value("${app.trust.twilio-secret}") String twilioSecret,
            @Value("${app.trust.twilio-template-sid}") String template,
            @Value("${app.trust.didit-key}") String diditKey,
            @Value("${app.trust.didit-workflow}") String workflow,
            @Value("${app.mail.frontend-url}") String frontendUrl) {
        this.json = json;
        this.verifyService = verifyService;
        this.twilioAuthorization = twilioKey.isBlank() || twilioSecret.isBlank() ? "" : "Basic "
                + Base64.getEncoder().encodeToString((twilioKey + ":" + twilioSecret).getBytes(StandardCharsets.UTF_8));
        this.template = template;
        this.diditKey = diditKey;
        this.workflow = workflow;
        this.frontendUrl = frontendUrl;
    }

    public boolean smsAvailable() {
        return verifyService.matches("VA[0-9a-fA-F]{32}") && !twilioAuthorization.isEmpty()
                && (template.isEmpty() || template.matches("HJ[0-9a-fA-F]{32}"));
    }

    public boolean identityAvailable() {
        return !diditKey.isBlank() && !workflow.isBlank() && frontendUrl.startsWith("https://");
    }

    public String sendSms(String phone) {
        require(smsAvailable(), "SMS verification hasn’t been configured.");
        String data = "To=" + form(phone) + "&Channel=sms"
                + (template.isEmpty() ? "" : "&TemplateSid=" + form(template));
        var response = twilio("Verifications", data, false);
        String sid = response.path("sid").asString();
        if (!sid.matches("VE[0-9a-fA-F]{32}")) {
            throw unavailable("SMS verification is temporarily unavailable.");
        }
        return sid;
    }

    public boolean checkSms(String sid, String phone, String code) {
        require(smsAvailable(), "SMS verification hasn’t been configured.");
        var result = twilio("VerificationCheck", "VerificationSid=" + form(sid) + "&Code=" + form(code), true);
        return result != null && "approved".equals(result.path("status").asString())
                && phone.equals(result.path("to").asString());
    }

    public HostedCheck startIdentity(UUID reference) {
        require(identityAvailable(), "Identity verification hasn’t been configured for HTTPS.");
        var requestBody = Map.of("workflow_id", workflow, "vendor_data", reference.toString(),
                "callback", frontendUrl.replaceFirst("/+$", "") + "/verification");
        var result = read(send(didit("").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(requestBody))).build()), false);
        try {
            UUID session = UUID.fromString(result.path("session_id").asString());
            return new HostedCheck(session, hostedUrl(result.path("url").asString()));
        } catch (IllegalArgumentException e) {
            throw unavailable("Identity verification is temporarily unavailable.");
        }
    }

    public Decision identityDecision(UUID session, UUID reference) {
        require(!diditKey.isBlank(), "Identity verification hasn’t been configured.");
        var result = read(send(didit(session + "/decision/").GET().build()), true);
        if (result == null) return new Decision("EXPIRED", null);
        if (!session.toString().equals(result.path("session_id").asString())
                || !reference.toString().equals(result.path("vendor_data").asString())) {
            throw unavailable("The verification result could not be matched to this account.");
        }
        String status = switch (result.path("status").asString()) {
            case "Approved" -> "live".equalsIgnoreCase(result.path("environment").asString())
                    ? "VERIFIED" : "DEMO_VERIFIED";
            case "Declined" -> "DECLINED";
            case "Expired", "Abandoned" -> "EXPIRED";
            default -> "PENDING";
        };
        String url = result.path("session_url").asString();
        return new Decision(status, status.equals("PENDING") && !url.isBlank() ? hostedUrl(url) : null);
    }

    public void eraseIdentity(UUID session) {
        require(!diditKey.isBlank(), "Identity erasure hasn’t been configured.");
        var response = send(didit(session + "/delete/").DELETE().build());
        if (response.statusCode() != 404 && (response.statusCode() < 200 || response.statusCode() >= 300)) {
            throw unavailable("Identity erasure will be retried.");
        }
    }

    private HttpRequest.Builder didit(String path) {
        return HttpRequest.newBuilder(URI.create(DIDIT + path)).timeout(Duration.ofSeconds(10))
                .header("x-api-key", diditKey).header("Accept", "application/json");
    }

    private JsonNode twilio(String path, String data, boolean allowMissing) {
        var request = HttpRequest.newBuilder(URI.create(TWILIO + verifyService + "/" + path))
                .timeout(Duration.ofSeconds(10)).header("Authorization", twilioAuthorization)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(data)).build();
        return read(send(request), allowMissing);
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable("The verification provider is temporarily unavailable.");
        } catch (IOException e) {
            throw unavailable("The verification provider is temporarily unavailable.");
        }
    }

    private JsonNode read(HttpResponse<String> response, boolean allowMissing) {
        if (allowMissing && response.statusCode() == 404) return null;
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw unavailable("The verification provider could not complete the request. Try again.");
        }
        try {
            var result = json.readTree(response.body());
            if (result != null && result.isObject()) return result;
        } catch (RuntimeException e) {
            throw unavailable("The verification provider returned an unreadable response.");
        }
        throw unavailable("The verification provider returned an unreadable response.");
    }

    private static String hostedUrl(String raw) {
        URI url;
        try {
            url = URI.create(raw);
        } catch (IllegalArgumentException failure) {
            throw unavailable("The verification provider returned an invalid hosted link.");
        }
        if (!"https".equals(url.getScheme()) || !"verify.didit.me".equals(url.getHost()) || url.getUserInfo() != null) {
            throw unavailable("The verification provider returned an invalid hosted link.");
        }
        return raw;
    }

    private static String form(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static void require(boolean configured, String message) {
        if (!configured) throw unavailable(message);
    }

    static TrustFailure unavailable(String message) {
        return new TrustFailure(HttpStatus.SERVICE_UNAVAILABLE, "VERIFICATION_UNAVAILABLE", message);
    }

    public record HostedCheck(UUID sessionId, String url) {}
    public record Decision(String status, String url) {}
}
