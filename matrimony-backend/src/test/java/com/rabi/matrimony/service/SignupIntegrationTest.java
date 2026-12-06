package com.rabi.matrimony.service;

import com.rabi.matrimony.controller.LoginController;
import com.rabi.matrimony.controller.ProfileController;
import com.rabi.matrimony.controller.SignupController;
import com.rabi.matrimony.dto.request.SignupRequest;
import com.rabi.matrimony.security.AccountSessionService;
import com.rabi.matrimony.security.AdminTotp;
import com.rabi.matrimony.security.EmailCryptoService;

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
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.admin.totp-secrets=00000000-0000-0000-0000-000000000029=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ",
        "app.auth.rate-limit.send-per-minute=100",
        "app.auth.rate-limit.verify-per-minute=100"
})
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
            assertEquals(401, get(client, LoginController.ADMIN_SESSION_PATH).statusCode());
            var invalid = postSignup(client, "invalid-email");
            assertEquals(400, invalid.statusCode());
            assertTrue(invalid.body().contains("\"code\":\"VALIDATION_FAILED\""));
            assertTrue(invalid.body().contains("\"email\":[\"Enter a valid email address\"]"));

            String email = "signup-" + UUID.randomUUID() + "@example.com";
            String hash = crypto.hashForLookup(email);
            var missingConsent = postWithCsrf(client, SignupController.SIGNUP_PATH,
                    "{\"email\":\"" + email + "\"}", csrf(client));
            assertEquals(400, missingConsent.statusCode());
            var errors = json(missingConsent.body()).path("fieldErrors");
            assertEquals("Accept the data-use notice to continue", errors.path("consentAccepted").get(0).asString());
            assertEquals("Confirm that you are here to seek marriage", errors.path("marriageIntentConfirmed").get(0).asString());
            assertEquals(0L, jdbc.sql("SELECT count(*) FROM account_private WHERE email_hash = :hash")
                    .param("hash", hash).query(Long.class).single());

            UUID accountId = null;
            try {
                var firstSignup = postSignup(client, email);
                assertEquals(202, firstSignup.statusCode());
                assertEquals("60", firstSignup.headers().firstValue("Retry-After").orElseThrow());
                var stored = jdbc.sql("""
                        SELECT a.id, a.role, a.status, p.email_encrypted, p.password_hash,
                               host(a.signup_ip) AS signup_ip, c.consent_version,
                               c.consent_accepted, c.marriage_intent_confirmed, c.accepted_at IS NOT NULL AS has_timestamp
                        FROM accounts a
                        JOIN account_private p ON a.id = p.account_id
                        JOIN consents c ON c.account_id = a.id
                        WHERE p.email_hash = :hash
                        """).param("hash", hash).query().singleRow();
                accountId = (UUID) stored.get("id");
                assertEquals("MEMBER", stored.get("role"));
                assertEquals("PENDING", stored.get("status"));
                assertNull(stored.get("password_hash"));
                assertEquals("127.0.0.1", stored.get("signup_ip"));
                assertEquals(SignupRequest.CONSENT_VERSION, stored.get("consent_version"));
                assertEquals(true, stored.get("consent_accepted"));
                assertEquals(true, stored.get("marriage_intent_confirmed"));
                assertEquals(true, stored.get("has_timestamp"));
                String encryptedEmail = (String) stored.get("email_encrypted");
                assertNotEquals(email, encryptedEmail);
                assertEquals(email, crypto.decrypt(encryptedEmail));

                long accountsBeforeRetry = accountCount();
                assertEquals(202, postSignup(client, email.toUpperCase(Locale.ROOT)).statusCode());
                assertEquals(accountsBeforeRetry, accountCount());

                assertEquals(202, postWithCsrf(client, SignupController.RESEND_PATH,
                        "{\"email\":\"" + email + "\"}", csrf(client)).statusCode());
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
                assertEquals(202, postSignup(client, email).statusCode());
                String resentCode = lastCode(2, email);
                assertNotEquals(code, resentCode);
                assertEquals(400, verifyCode(client, email, code).statusCode());
                String signupVerification = "{\"email\":\"" + email + "\",\"code\":\"" + resentCode + "\"}";
                assertEquals(403, post(client, SignupController.VERIFY_PATH, signupVerification).statusCode());
                assertEquals(401, get(client, LoginController.SESSION_PATH).statusCode());

                var signupCsrf = csrf(client);
                var verifiedSignup = postWithCsrf(client, SignupController.VERIFY_PATH, signupVerification, signupCsrf);
                assertEquals(204, verifiedSignup.statusCode());
                String signupToken = accessCookie(cookies);
                assertAccessCookie(verifiedSignup);

                var newMemberSession = get(client, LoginController.SESSION_PATH);
                assertEquals(200, newMemberSession.statusCode());
                assertEquals(accountId.toString(), json(newMemberSession.body()).path("accountId").asString());
                assertEquals("MEMBER", json(newMemberSession.body()).path("role").asString());
                assertFalse(json(newMemberSession.body()).path("phoneVerificationRequired").asBoolean());
                assertEquals(404, get(client, ProfileController.PROFILE_PATH).statusCode());
                assertEquals(403, get(client, LoginController.ADMIN_SESSION_PATH).statusCode());
                assertEquals("ACTIVE", jdbc.sql("SELECT status FROM accounts WHERE id = :id")
                        .param("id", accountId).query(String.class).single());
                assertEquals(0L, jdbc.sql("SELECT count(*) FROM email_otps WHERE account_id = :id")
                        .param("id", accountId).query(Long.class).single());

                assertEquals(204, postWithCsrf(client, LoginController.LOGOUT_PATH, "", csrf(client)).statusCode());
                assertEquals(401, getWithAccessCookie(client, LoginController.SESSION_PATH, signupToken).statusCode());
                assertEquals(400, verifyCode(client, email, resentCode).statusCode());
                assertEquals(401, get(client, LoginController.SESSION_PATH).statusCode());

                String emailJson = "{\"email\":\"" + email + "\"}";
                assertEquals(403, post(client, LoginController.LOGIN_PATH, emailJson).statusCode());

                var csrf = csrf(client);
                assertEquals(202, postWithCsrf(client, LoginController.LOGIN_PATH, emailJson, csrf).statusCode());
                String loginCode = lastCode(3, email);
                String loginJson = "{\"email\":\"" + email + "\",\"code\":\"" + loginCode + "\"}";
                assertEquals(403, post(client, LoginController.VERIFY_PATH, loginJson).statusCode());
                String wrongLoginCode = loginCode.equals("000000") ? "000001" : "000000";
                String wrongLoginJson = "{\"email\":\"" + email + "\",\"code\":\"" + wrongLoginCode + "\"}";
                assertEquals(400, postWithCsrf(client, LoginController.VERIFY_PATH, wrongLoginJson, csrf).statusCode());
                var authenticated = postWithCsrf(client, LoginController.VERIFY_PATH, loginJson, csrf);
                assertEquals(204, authenticated.statusCode());
                assertNotEquals(signupToken, accessCookie(cookies));
                assertAccessCookie(authenticated);

                var session = get(client, LoginController.SESSION_PATH);
                assertEquals(200, session.statusCode());
                assertEquals(accountId.toString(), json(session.body()).path("accountId").asString());
                assertEquals("MEMBER", json(session.body()).path("role").asString());
                assertEquals(403, get(client, LoginController.ADMIN_SESSION_PATH).statusCode());
                assertEquals(403, post(client, LoginController.LOGOUT_PATH, "").statusCode());

                var signedInCsrf = csrf(client);
                assertEquals(400, postWithCsrf(client, LoginController.VERIFY_PATH, loginJson, signedInCsrf).statusCode());
                var logout = postWithCsrf(client, LoginController.LOGOUT_PATH, "", csrf(client));
                assertEquals(204, logout.statusCode(), logout.body());
                assertEquals(401, get(client, LoginController.SESSION_PATH).statusCode());

                jdbc.sql("UPDATE accounts SET role = 'ADMIN' WHERE id = :id")
                        .param("id", accountId).update();
                var adminCsrf = csrf(client);
                assertEquals(202, postWithCsrf(client, LoginController.LOGIN_PATH, emailJson, adminCsrf).statusCode());
                String adminCode = lastCode(4, email);
                String adminJson = "{\"email\":\"" + email + "\",\"code\":\"" + adminCode + "\"}";
                var unenrolled = postWithCsrf(client, LoginController.VERIFY_PATH, adminJson, adminCsrf);
                assertEquals(403, unenrolled.statusCode());
                assertEquals("ADMIN_TOTP_NOT_CONFIGURED", json(unenrolled.body()).path("code").asString());
                assertEquals(401, get(client, LoginController.ADMIN_SESSION_PATH).statusCode());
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

    @Test
    void adminRequiresBothFactorsAndCannotReuseAnAuthenticatorStep() throws Exception {
        UUID adminId = UUID.fromString("00000000-0000-0000-0000-000000000029");
        String email = "admin-" + UUID.randomUUID() + "@example.com";
        String emailJson = "{\"email\":\"" + email + "\"}";
        byte[] secret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
        assertEquals("287082", AdminTotp.codeForStep(secret, 59 / 30));
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, 'ADMIN', 'ACTIVE')")
                .param("id", adminId).update();
        jdbc.sql("""
                INSERT INTO account_private (account_id, email_encrypted, email_hash) VALUES (:id, :email, :hash)
                """).param("id", adminId).param("email", crypto.encrypt(email))
                .param("hash", crypto.hashForLookup(email)).update();

        try (var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            startAdminChallenge(client, email, emailJson, 1);
            assertEquals(401, get(client, LoginController.ADMIN_SESSION_PATH).statusCode());
            var token = csrf(client);
            var code = AdminTotp.codeForStep(secret, Instant.now().getEpochSecond() / 30);
            String codeJson = "{\"code\":\"" + code + "\"}";
            assertEquals(403, post(client, LoginController.ADMIN_VERIFY_PATH, codeJson).statusCode());
            assertEquals(204, postWithCsrf(client, LoginController.ADMIN_VERIFY_PATH, codeJson, token).statusCode());
            var session = get(client, LoginController.ADMIN_SESSION_PATH);
            assertEquals(200, session.statusCode());
            assertEquals("ADMIN", json(session.body()).path("role").asString());
            assertEquals(204, postWithCsrf(client, LoginController.LOGOUT_PATH, "", csrf(client)).statusCode());

            startAdminChallenge(client, email, emailJson, 2);
            assertEquals(400, postWithCsrf(client, LoginController.ADMIN_VERIFY_PATH, codeJson, csrf(client)).statusCode());
            assertEquals(401, get(client, LoginController.ADMIN_SESSION_PATH).statusCode());
            assertEquals(2L, jdbc.sql("SELECT count(*) FROM admin_audit_log WHERE admin_account_id = :id")
                    .param("id", adminId).query(Long.class).single());
        } finally {
            jdbc.sql("DELETE FROM admin_audit_log WHERE admin_account_id = :id").param("id", adminId).update();
            jdbc.sql("DELETE FROM account_private WHERE account_id = :id").param("id", adminId).update();
            jdbc.sql("DELETE FROM accounts WHERE id = :id").param("id", adminId).update();
        }
    }

    private void startAdminChallenge(HttpClient client, String email, String emailJson, int deliveries) throws Exception {
        var token = csrf(client);
        assertEquals(202, postWithCsrf(client, LoginController.LOGIN_PATH, emailJson, token).statusCode());
        String emailCode = lastCode(deliveries, email);
        String verification = "{\"email\":\"" + email + "\",\"code\":\"" + emailCode + "\"}";
        var step = postWithCsrf(client, LoginController.VERIFY_PATH, verification, token);
        assertEquals(202, step.statusCode());
        assertEquals("ADMIN_TOTP", json(step.body()).path("next").asString());
    }

    private HttpResponse<String> postSignup(HttpClient client, String email) throws Exception {
        return postWithCsrf(client, SignupController.SIGNUP_PATH, """
                {"email":"%s","consentAccepted":true,"marriageIntentConfirmed":true,"consentVersion":"signup-v2"}
                """.formatted(email), csrf(client));
    }

    private HttpResponse<String> verifyCode(HttpClient client, String email, String code) throws Exception {
        return postWithCsrf(client, SignupController.VERIFY_PATH,
                "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}", csrf(client));
    }

    private HttpResponse<String> post(HttpClient client, String path, String json) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .header("X-Forwarded-For", "192.0.2.45")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String accessCookie(CookieManager cookies) {
        var stored = cookies.getCookieStore().getCookies();
        assertTrue(stored.stream().noneMatch(cookie -> cookie.getName().equalsIgnoreCase("JSESSIONID")));
        return stored.stream().filter(cookie -> cookie.getName().equals(AccountSessionService.COOKIE_NAME))
                .findFirst().orElseThrow().getValue();
    }

    private void assertAccessCookie(HttpResponse<String> response) {
        var setCookies = response.headers().allValues("set-cookie");
        assertTrue(setCookies.stream().noneMatch(header -> header.startsWith("JSESSIONID=")));
        assertTrue(setCookies.stream().anyMatch(header -> header.startsWith(AccountSessionService.COOKIE_NAME + "=")
                && header.contains("HttpOnly") && header.contains("SameSite=Lax")));
    }

    private HttpResponse<String> getWithAccessCookie(HttpClient client, String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Cookie", AccountSessionService.COOKIE_NAME + "=" + token).GET().build();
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
                .header("X-Forwarded-For", "192.0.2.45")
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
