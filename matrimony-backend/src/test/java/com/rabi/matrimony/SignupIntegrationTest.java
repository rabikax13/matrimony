package com.rabi.matrimony;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.mockito.ArgumentCaptor;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SignupIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private EmailCryptoService crypto;

    @MockitoBean
    private JavaMailSender mailbox;

    @Test
    void validatesRequestsAndStoresOnePendingAccountPerEmail() throws Exception {
        var cookies = new CookieManager();
        try (HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build()) {
            var invalid = postSignup(client, "invalid-email");
            assertEquals(400, invalid.statusCode());
            assertTrue(invalid.body().contains("\"code\":\"VALIDATION_FAILED\""));
            assertTrue(invalid.body().contains("\"email\":[\"Enter a valid email address\"]"));

            String email = "signup-" + UUID.randomUUID() + "@example.com";
            String hash = crypto.hashForLookup(email);
            UUID accountId = null;
            try {
                assertEquals(202, postSignup(client, email).statusCode());
                var stored = jdbc.sql("""
                        SELECT a.id, a.role, a.status, p.email_encrypted, p.password_hash
                        FROM accounts a JOIN account_private p ON a.id = p.account_id
                        WHERE p.email_hash = :hash
                        """).param("hash", hash).query().singleRow();
                accountId = (UUID) stored.get("id");
                assertEquals("MEMBER", stored.get("role"));
                assertEquals("PENDING", stored.get("status"));
                assertNull(stored.get("password_hash"));
                String encryptedEmail = (String) stored.get("email_encrypted");
                assertNotEquals(email, encryptedEmail);
                assertEquals(email, crypto.decrypt(encryptedEmail));

                long accountsBeforeRetry = accountCount();
                assertEquals(202, postSignup(client, email.toUpperCase(Locale.ROOT)).statusCode());
                assertEquals(accountsBeforeRetry, accountCount());

                assertEquals(202, post(client, SignupController.RESEND_PATH,
                        "{\"email\":\"" + email + "\"}").statusCode());
                String code = lastCode(1, email);
                String storedHash = jdbc.sql("SELECT code_hash FROM email_otps WHERE account_id = :id")
                        .param("id", accountId).query(String.class).single();
                assertEquals(crypto.hashSignupCode(accountId, code), storedHash);

                String wrongCode = code.equals("000000") ? "000001" : "000000";
                for (int attempt = 0; attempt < 5; attempt++) {
                    assertEquals(400, verifyCode(client, email, wrongCode).statusCode());
                }
                assertEquals(400, verifyCode(client, email, code).statusCode());

                jdbc.sql("""
                        UPDATE email_otps SET expires_at = CURRENT_TIMESTAMP - INTERVAL '2 minutes',
                            resend_after = CURRENT_TIMESTAMP - INTERVAL '1 minute', failed_attempts = 0
                        WHERE account_id = :id
                        """).param("id", accountId).update();
                assertEquals(400, verifyCode(client, email, code).statusCode());
                assertEquals(202, post(client, SignupController.RESEND_PATH,
                        "{\"email\":\"" + email + "\"}").statusCode());
                String resentCode = lastCode(2, email);
                assertEquals(204, verifyCode(client, email, resentCode).statusCode());
                assertEquals(400, verifyCode(client, email, resentCode).statusCode());
                assertEquals("ACTIVE", jdbc.sql("SELECT status FROM accounts WHERE id = :id")
                        .param("id", accountId).query(String.class).single());
                assertEquals(0L, jdbc.sql("SELECT count(*) FROM email_otps WHERE account_id = :id")
                        .param("id", accountId).query(Long.class).single());

                assertEquals(401, get(client, LoginController.SESSION_PATH).statusCode());
                String emailJson = "{\"email\":\"" + email + "\"}";
                assertEquals(403, post(client, LoginController.LOGIN_PATH, emailJson).statusCode());

                var csrf = csrf(client);
                String anonymousSession = cookies.getCookieStore().getCookies().getFirst().getValue();
                assertEquals(202, postWithCsrf(client, LoginController.LOGIN_PATH, emailJson, csrf).statusCode());
                String loginCode = lastCode(3, email);
                String loginJson = "{\"email\":\"" + email + "\",\"code\":\"" + loginCode + "\"}";
                assertEquals(403, post(client, LoginController.VERIFY_PATH, loginJson).statusCode());
                var authenticated = postWithCsrf(client, LoginController.VERIFY_PATH, loginJson, csrf);
                assertEquals(204, authenticated.statusCode());
                assertNotEquals(anonymousSession, cookies.getCookieStore().getCookies().getFirst().getValue());
                assertTrue(authenticated.headers().allValues("set-cookie").stream()
                        .anyMatch(header -> header.contains("HttpOnly") && header.contains("SameSite=Lax")));

                var session = get(client, LoginController.SESSION_PATH);
                assertEquals(200, session.statusCode());
                assertEquals(accountId.toString(), json(session.body()).path("accountId").asString());
                assertEquals("MEMBER", json(session.body()).path("role").asString());
                assertEquals(403, post(client, LoginController.LOGOUT_PATH, "").statusCode());

                var signedInCsrf = csrf(client);
                assertEquals(400, postWithCsrf(client, LoginController.VERIFY_PATH, loginJson, signedInCsrf).statusCode());
                assertEquals(204, postWithCsrf(client, LoginController.LOGOUT_PATH, "", signedInCsrf).statusCode());
                assertEquals(401, get(client, LoginController.SESSION_PATH).statusCode());
            } finally {
                if (accountId != null) {
                    jdbc.sql("DELETE FROM account_private WHERE account_id = :id")
                            .param("id", accountId).update();
                    jdbc.sql("DELETE FROM accounts WHERE id = :id")
                            .param("id", accountId).update();
                }
            }
        }
    }

    private HttpResponse<String> postSignup(HttpClient client, String email) throws Exception {
        return post(client, SignupController.SIGNUP_PATH, "{\"email\":\"" + email + "\"}");
    }

    private HttpResponse<String> verifyCode(HttpClient client, String email, String code) throws Exception {
        return post(client, SignupController.VERIFY_PATH,
                "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}");
    }

    private HttpResponse<String> post(HttpClient client, String path, String json) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private tools.jackson.databind.JsonNode csrf(HttpClient client) throws Exception {
        var response = get(client, LoginController.CSRF_PATH);
        assertEquals(200, response.statusCode());
        return json(response.body());
    }

    private tools.jackson.databind.JsonNode json(String body) {
        return tools.jackson.databind.json.JsonMapper.builder().build().readTree(body);
    }

    private HttpResponse<String> postWithCsrf(HttpClient client, String path, String body,
                                               tools.jackson.databind.JsonNode csrf) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .header(csrf.path("headerName").asString(), csrf.path("token").asString())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String lastCode(int deliveries, String email) {
        var messages = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailbox, times(deliveries)).send(messages.capture());
        var message = messages.getValue();
        assertArrayEquals(new String[] {email}, message.getTo());
        var match = java.util.regex.Pattern.compile("\\b[0-9]{6}\\b").matcher(message.getText());
        assertTrue(match.find());
        return match.group();
    }

    private long accountCount() {
        return jdbc.sql("SELECT count(*) FROM accounts").query(Long.class).single();
    }
}
