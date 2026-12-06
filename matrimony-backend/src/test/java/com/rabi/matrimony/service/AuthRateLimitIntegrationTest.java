package com.rabi.matrimony.service;

import com.rabi.matrimony.controller.LoginController;
import com.rabi.matrimony.controller.SignupController;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.json.JsonMapper;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.auth.rate-limit.send-per-minute=2",
        "app.auth.rate-limit.verify-per-minute=2"
})
class AuthRateLimitIntegrationTest {

    @LocalServerPort
    private int port;

    @MockitoBean
    private JavaMailSender mailbox;

    @Test
    void sharesLimitsAcrossActionsAndEmailsWithoutTrustingForwardedAddresses() throws Exception {
        try (var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            var csrfResponse = client.send(HttpRequest.newBuilder(uri(LoginController.CSRF_PATH)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, csrfResponse.statusCode());
            var csrf = JsonMapper.builder().build().readTree(csrfResponse.body());
            String header = csrf.path("headerName").asString();
            String token = csrf.path("token").asString();

            assertEquals(400, post(client, SignupController.SIGNUP_PATH, "{\"email\":\"bad\"}",
                    header, token, "192.0.2.1").statusCode());
            assertEquals(202, post(client, SignupController.RESEND_PATH, emailJson(), header, token,
                    "192.0.2.2").statusCode());
            assertLimited(post(client, LoginController.LOGIN_PATH, emailJson(), header, token, "192.0.2.3"));

            assertEquals(400, post(client, SignupController.VERIFY_PATH, codeJson(), header, token,
                    "192.0.2.4").statusCode());
            assertEquals(400, post(client, LoginController.VERIFY_PATH, codeJson(), header, token,
                    "192.0.2.5").statusCode());
            assertLimited(post(client, LoginController.VERIFY_PATH, codeJson(), header, token, "192.0.2.6"));
            verifyNoInteractions(mailbox);
        }
    }

    private HttpResponse<String> post(HttpClient client, String path, String body, String header,
                                      String token, String forwardedAddress) throws Exception {
        var request = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .header(header, token)
                .header("X-Forwarded-For", forwardedAddress)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private String emailJson() {
        return "{\"email\":\"" + UUID.randomUUID() + "@example.com\"}";
    }

    private String codeJson() {
        return "{\"email\":\"" + UUID.randomUUID() + "@example.com\",\"code\":\"000000\"}";
    }

    private void assertLimited(HttpResponse<String> response) {
        assertEquals(429, response.statusCode());
        assertEquals("RATE_LIMITED", JsonMapper.builder().build().readTree(response.body()).path("code").asString());
        int delay = Integer.parseInt(response.headers().firstValue("Retry-After").orElseThrow());
        assertTrue(delay >= 1 && delay <= 60);
    }
}
