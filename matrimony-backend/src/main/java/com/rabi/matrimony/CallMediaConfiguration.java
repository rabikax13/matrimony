package com.rabi.matrimony;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Component
class CallMediaConfiguration {
    private final List<String> relayUrls;
    private final String relaySecret;

    CallMediaConfiguration(@Value("${app.calls.turn-urls:}") String urls,
                           @Value("${app.calls.turn-secret:}") String secret) {
        relayUrls = Arrays.stream(urls.split(",")).map(String::strip).filter(url -> !url.isEmpty()).toList();
        relaySecret = secret;
        if (relayUrls.isEmpty() != relaySecret.isBlank()
                || relayUrls.stream().anyMatch(url -> !url.matches("turns?:[^\\s/]+"))) {
            throw new IllegalArgumentException("Configure CALL_TURN_URLS and CALL_TURN_SECRET together using TURN URLs.");
        }
    }

    Configuration forAccount(UUID account) {
        if (relayUrls.isEmpty()) return new Configuration(List.of(), "all");

        String username = Instant.now().plusSeconds(3900).getEpochSecond() + ":" + account;
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(relaySecret.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            String credential = Base64.getEncoder().encodeToString(mac.doFinal(username.getBytes(StandardCharsets.UTF_8)));
            return new Configuration(List.of(new IceServer(relayUrls, username, credential)), "relay");
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Could not issue call relay credentials", exception);
        }
    }

    record Configuration(List<IceServer> iceServers, String iceTransportPolicy) {}
    record IceServer(List<String> urls, String username, String credential) {}
}
