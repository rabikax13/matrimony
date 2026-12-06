package com.rabi.matrimony.service;

import com.rabi.matrimony.controller.AccountErasureController;
import com.rabi.matrimony.controller.AccountExportController;
import com.rabi.matrimony.controller.LoginController;
import com.rabi.matrimony.controller.ProfileController;
import com.rabi.matrimony.controller.SignupController;
import com.rabi.matrimony.controller.TrustVerificationController;
import com.rabi.matrimony.exception.TrustFailure;
import com.rabi.matrimony.integration.VerificationProviders;
import com.rabi.matrimony.security.EmailCryptoService;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import com.rabi.matrimony.repository.AccountPrivateRepository;
import com.rabi.matrimony.repository.AccountRepository;
import com.rabi.matrimony.repository.MobileOtpRepository;
import com.rabi.matrimony.security.AccountSessionService;
import jakarta.servlet.http.Cookie;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest(properties = "app.trust.demo=true")
class TrustPhaseIntegrationTest {

    @Autowired WebApplicationContext context;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired EmailCryptoService crypto;
    @Autowired AccountRepository accounts;
    @Autowired AccountPrivateRepository privateAccounts;
    @Autowired MobileOtpRepository mobileOtps;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean JavaMailSender mail;

    @Test
    void allowsOptionalPhoneAndIdentityVerificationAndSupportsExportAndErasure() throws Exception {
        var mvc = webAppContextSetup(context).apply(springSecurity()).build();
        String email = "trust-" + UUID.randomUUID() + "@example.test";
        String signup = """
                {"email":"%s","consentVersion":"signup-v2","consentAccepted":true,"marriageIntentConfirmed":true}
                """.formatted(email);
        mvc.perform(post(SignupController.SIGNUP_PATH).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(signup))
                .andExpect(status().isAccepted());
        String verifyEmail = """
                {"email":"%s","code":"%s"}
                """.formatted(email, lastCode(1));
        var signedIn = mvc.perform(post(SignupController.VERIFY_PATH).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(verifyEmail)).andExpect(status().isNoContent()).andReturn();
        var session = authCookie(signedIn);
        assertNull(signedIn.getRequest().getSession(false));
        var who = mvc.perform(get(LoginController.SESSION_PATH).cookie(session))
                .andExpect(jsonPath("$.phoneVerificationRequired").value(false)).andReturn();
        UUID id = UUID.fromString(json.readTree(who.getResponse().getContentAsByteArray()).path("accountId").asString());
        mvc.perform(get(ProfileController.PROFILE_PATH).cookie(session)).andExpect(status().isNotFound());
        mvc.perform(post(TrustVerificationController.START_IDENTITY).cookie(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"consentAccepted\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DEMO_VERIFIED"));


        String phone = "+918756432189";
        mvc.perform(post(TrustVerificationController.SEND_PHONE).cookie(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"" + phone + "\"}"))
                .andExpect(status().isAccepted());
        String phoneCode = lastCode(2);
        String wrongCode = phoneCode.equals("000000") ? "000001" : "000000";
        mvc.perform(post(TrustVerificationController.VERIFY_PHONE).cookie(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + wrongCode + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PHONE_OTP"));
        mvc.perform(post(TrustVerificationController.VERIFY_PHONE).cookie(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + phoneCode + "\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(get(ProfileController.PROFILE_PATH).cookie(session)).andExpect(status().isNotFound());
        mvc.perform(get(LoginController.SESSION_PATH).cookie(session))
                .andExpect(jsonPath("$.phoneVerificationRequired").value(false));
        String encrypted = jdbc.sql("SELECT verified_phone_encrypted FROM account_private WHERE account_id = :id")
                .param("id", id).query(String.class).single();
        assertNotEquals(phone, encrypted);

        mvc.perform(post(TrustVerificationController.START_IDENTITY).cookie(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"consentAccepted\":false}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(TrustVerificationController.START_IDENTITY).cookie(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"consentAccepted\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DEMO_VERIFIED"));
        mvc.perform(get(AccountExportController.PATH)).andExpect(status().isUnauthorized());
        var export = mvc.perform(get(AccountExportController.PATH).cookie(session))
                .andExpect(request().asyncStarted()).andReturn();
        byte[] body = mvc.perform(asyncDispatch(export)).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"matrimony-data.zip\""))
                .andReturn().getResponse().getContentAsByteArray();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(body), StandardCharsets.UTF_8)) {
            assertEquals("account.json", zip.getNextEntry().getName());
            var data = json.readTree(zip.readAllBytes());
            assertEquals(email, data.path("privateDetails").path("email").asString());
            assertEquals(phone, data.path("privateDetails").path("verifiedPhone").asString());
            assertEquals("DEMO_VERIFIED", data.path("identityVerification").get(0).path("status").asString());
            assertFalse(data.toString().contains(encrypted));
        }

        mvc.perform(delete(AccountErasureController.PATH).cookie(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"confirmation\":\"DELETE\"}"))
                .andExpect(status().isNoContent());
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM account_private WHERE account_id = :id")
                .param("id", id).query(Long.class).single());
        assertEquals(0L, jdbc.sql("SELECT count(*) FROM identity_verifications WHERE account_id = :id")
                .param("id", id).query(Long.class).single());
    }

    @Test
    void signsUpAndSignsInByMobileWithoutEmailAndKeepsDemoSeparateFromLiveSms() throws Exception {
        var mvc = webAppContextSetup(context).apply(springSecurity()).build();
        String mobile = "+917654352189";
        String signup = """
                {"mobile":"76543 52189","consentVersion":"signup-v2","consentAccepted":true,"marriageIntentConfirmed":true}
                """;
        mvc.perform(post(SignupController.SIGNUP_PATH).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(signup))
                .andExpect(status().isAccepted()).andExpect(header().string("X-Matrimony-OTP-Delivery", "mailpit"));
        var message = lastMessage(1);
        assertArrayEquals(new String[]{MobileOtpService.DEMO_INBOX}, message.getTo());
        assertEquals("Your Matrimony demo mobile signup code", message.getSubject());
        String signupCode = readCode(message);

        String wrongCode = signupCode.equals("000000") ? "000001" : "000000";
        mvc.perform(post(SignupController.VERIFY_PATH).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(mobileCode(mobile, wrongCode)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_OTP"));
        var signupResult = mvc.perform(post(SignupController.VERIFY_PATH).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(mobileCode(mobile, signupCode)))
                .andExpect(status().isNoContent()).andReturn();
        var signupSession = authCookie(signupResult);
        assertNull(signupResult.getRequest().getSession(false));
        mvc.perform(get(TrustVerificationController.PATH).cookie(signupSession))
                .andExpect(status().isOk()).andExpect(jsonPath("$.demoPhone").value(true))
                .andExpect(jsonPath("$.emailVerified").value(false));
        var row = jdbc.sql("""
                SELECT email_encrypted, email_hash, login_mobile_encrypted, login_mobile_method
                FROM account_private WHERE login_mobile_hash = :hash AND login_mobile_method = 'DEMO'
                """).param("hash", crypto.hashMobileForLookup(mobile)).query().singleRow();
        assertNull(row.get("email_encrypted"));
        assertNull(row.get("email_hash"));
        assertEquals("DEMO", row.get("login_mobile_method"));
        assertEquals(mobile, crypto.decrypt((String) row.get("login_mobile_encrypted")));
        mvc.perform(post(LoginController.LOGOUT_PATH).cookie(signupSession).with(csrf()))
                .andExpect(status().isNoContent());

        mvc.perform(post(LoginController.LOGIN_PATH).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"mobile\":\"" + mobile + "\"}")).andExpect(status().isAccepted());
        var loginMessage = lastMessage(2);
        assertEquals("Your Matrimony demo mobile login code", loginMessage.getSubject());
        String loginCode = readCode(loginMessage);
        var realProvider = mock(VerificationProviders.class);
        when(realProvider.smsAvailable()).thenReturn(true);
        var live = new MobileOtpService(accounts, privateAccounts, mobileOtps, crypto, realProvider, mail, false, "localhost", "test@example.test");
        var isolatedResult = new TransactionTemplate(transactions).execute(status -> live.verifyLogin(mobile, loginCode));
        assertNotNull(isolatedResult);
        assertTrue(isolatedResult.isEmpty());
        verify(realProvider, never()).checkSms(anyString(), anyString(), anyString());
        var localMailRequired = new MobileOtpService(accounts, privateAccounts, mobileOtps, crypto, realProvider, mail, true,
                "smtp.example.test", "test@example.test");
        assertThrows(TrustFailure.class, localMailRequired::requireAvailable);

        mvc.perform(post(LoginController.VERIFY_PATH).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(mobileCode(mobile, loginCode))).andExpect(status().isNoContent());
        mvc.perform(post(LoginController.VERIFY_PATH).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(mobileCode(mobile, loginCode))).andExpect(status().isBadRequest());
    }

    private Cookie authCookie(MvcResult result) {
        var cookie = result.getResponse().getCookie(AccountSessionService.COOKIE_NAME);
        assertNotNull(cookie);
        assertTrue(cookie.isHttpOnly());
        return cookie;
    }

    private String mobileCode(String mobile, String code) {
        return "{\"mobile\":\"" + mobile + "\",\"code\":\"" + code + "\"}";
    }

    private String lastCode(int messages) {
        return readCode(lastMessage(messages));
    }

    private SimpleMailMessage lastMessage(int messages) {
        var capture = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail, times(messages)).send(capture.capture());
        return capture.getValue();
    }

    private String readCode(SimpleMailMessage message) {
        var match = Pattern.compile("\\b[0-9]{6}\\b").matcher(message.getText());
        assertTrue(match.find());
        return match.group();
    }
}
