package com.rabi.matrimony;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest
@Transactional
class AccountErasureIntegrationTest {

    private static final String PATH = AccountErasureController.PATH;
    private static final String CONFIRM = "{\"confirmation\":\"DELETE\"}";

    @Autowired WebApplicationContext context;
    @Autowired JdbcClient jdbc;
    @Autowired PhotoErasureQueue queue;
    @MockitoBean PhotoObjectStorage storage;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void requiresSessionCsrfAndExplicitConfirmation() throws Exception {
        assertUnauthorizedWithoutSession();
        UUID owner = account();
        var session = session(owner);
        mvc.perform(delete(PATH).session(session).contentType(MediaType.APPLICATION_JSON).content(CONFIRM))
                .andExpect(status().isForbidden());
        mvc.perform(delete(PATH).session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmation\":\"delete\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.confirmation[0]").exists());
        assertEquals(1, count("accounts", "id", owner));
    }

    @Test
    void erasesOnlyTheSignedInAccountAndItsRelationshipsAndRevokesBothSessions() throws Exception {
        UUID owner = account();
        UUID other = account();
        UUID profile = profile(owner);
        UUID otherProfile = profile(other);
        UUID photo = UUID.randomUUID();
        UUID interest = UUID.randomUUID();
        UUID report = UUID.randomUUID();

        jdbc.sql("""
                INSERT INTO account_private (account_id, email_encrypted, email_hash, contact_number_encrypted)
                VALUES (:id, 'encrypted', :hash, 'encrypted-contact')
                """).param("id", owner).param("hash", owner.toString()).update();
        jdbc.sql("""
                INSERT INTO consents (account_id, consent_version, consent_accepted, marriage_intent_confirmed)
                VALUES (:id, 'signup-v1', true, true)
                """).param("id", owner).update();
        jdbc.sql("""
                INSERT INTO email_otps (account_id, code_hash, expires_at, resend_after, purpose)
                VALUES (:id, 'test-hash', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'LOGIN')
                """).param("id", owner).update();
        jdbc.sql("INSERT INTO partner_preferences (id, profile_id) VALUES (:id, :profile)")
                .param("id", UUID.randomUUID()).param("profile", profile).update();
        jdbc.sql("""
                INSERT INTO photos (id, profile_id, storage_key, photo_type)
                VALUES (:id, :profile, :key, 'image/jpeg')
                """).param("id", photo).param("profile", profile)
                .param("key", "profiles/" + profile + "/test.jpg").update();
        jdbc.sql("""
                INSERT INTO interests (id, sender_profile_id, receiver_profile_id, status, responded_at)
                VALUES (:id, :owner, :other, 'ACCEPTED', CURRENT_TIMESTAMP)
                """).param("id", interest).param("owner", profile).param("other", otherProfile).update();
        jdbc.sql("""
                INSERT INTO chat_messages (id, interest_id, sender_profile_id, message_text)
                VALUES (:id, :interest, :other, 'A shared message')
                """).param("id", UUID.randomUUID()).param("interest", interest).param("other", otherProfile).update();
        jdbc.sql("INSERT INTO blocks (blocker_profile_id, blocked_profile_id) VALUES (:other, :owner)")
                .param("owner", profile).param("other", otherProfile).update();
        jdbc.sql("""
                INSERT INTO reports (id, reporter_profile_id, reported_profile_id, reason)
                VALUES (:id, :other, :owner, 'SPAM')
                """).param("id", report).param("owner", profile).param("other", otherProfile).update();
        jdbc.sql("""
                INSERT INTO admin_audit_log (action, target_id)
                VALUES ('PROFILE_APPROVED', :profile), ('PHOTO_APPROVED', :photo),
                    ('MEMBER_REPORT_REVIEWED', :report), ('PROFILE_APPROVED', :other)
                """).param("profile", profile).param("photo", photo).param("report", report).param("other", otherProfile).update();

        var current = session(owner);
        var second = session(owner);
        mvc.perform(get(LoginController.SESSION_PATH).session(second)).andExpect(status().isOk());
        mvc.perform(delete(PATH).session(current).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmation\":\"DELETE\",\"accountId\":\"" + other + "\"}"))
                .andExpect(status().isNoContent());
        assertTrue(current.isInvalid());
        mvc.perform(get(LoginController.SESSION_PATH).session(second)).andExpect(status().isUnauthorized());
        assertTrue(second.isInvalid());

        assertEquals(0, count("accounts", "id", owner));
        assertEquals(0, count("account_private", "account_id", owner));
        assertEquals(0, count("consents", "account_id", owner));
        assertEquals(0, count("email_otps", "account_id", owner));
        assertEquals(0, count("profiles", "id", profile));
        assertEquals(0, count("partner_preferences", "profile_id", profile));
        assertEquals(0, count("photos", "id", photo));
        assertEquals(0, count("interests", "id", interest));
        assertEquals(0, count("chat_messages", "interest_id", interest));
        assertEquals(0, count("blocks", "blocked_profile_id", profile));
        assertEquals(0, count("reports", "id", report));
        for (UUID target : List.of(profile, photo, report)) assertEquals(0, count("admin_audit_log", "target_id", target));
        assertEquals(1, count("accounts", "id", other));
        assertEquals(1, count("profiles", "id", otherProfile));
        assertEquals(1, count("admin_audit_log", "target_id", otherProfile));
        assertEquals(1, count("photo_erasure_queue", "profile_id", profile));
    }

    @Test
    void retriesUnfinishedPhotoCleanupAfterStorageRecovers() {
        UUID profile = UUID.randomUUID();
        String prefix = "profiles/" + profile + "/";
        jdbc.sql("INSERT INTO photo_erasure_queue (profile_id) VALUES (:id)").param("id", profile).update();
        when(storage.eraseBatch(prefix)).thenThrow(PhotoUploadException.storageUnavailable()).thenReturn(false, true);

        queue.removeNext();
        assertEquals(1, count("photo_erasure_queue", "profile_id", profile));
        assertTrue(jdbc.sql("SELECT next_attempt_at > clock_timestamp() FROM photo_erasure_queue WHERE profile_id = :id")
                .param("id", profile).query(Boolean.class).single());
        jdbc.sql("UPDATE photo_erasure_queue SET next_attempt_at = CURRENT_TIMESTAMP WHERE profile_id = :id")
                .param("id", profile).update();
        queue.removeNext();
        assertEquals(1, count("photo_erasure_queue", "profile_id", profile));
        jdbc.sql("UPDATE photo_erasure_queue SET next_attempt_at = CURRENT_TIMESTAMP WHERE profile_id = :id")
                .param("id", profile).update();
        queue.removeNext();
        assertEquals(0, count("photo_erasure_queue", "profile_id", profile));
        verify(storage, times(3)).eraseBatch(prefix);
    }

    private void assertUnauthorizedWithoutSession() throws Exception {
        mvc.perform(delete(PATH).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(CONFIRM))
                .andExpect(status().isUnauthorized());
    }

    private UUID account() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, 'MEMBER', 'ACTIVE')").param("id", id).update();
        return id;
    }

    private UUID profile(UUID account) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO profiles (id, account_id, full_name, gender, date_of_birth, marital_status,
                                      height_cm, city, education, occupation, approval_status)
                VALUES (:id, :account, 'Erasure Test Profile', 'FEMALE', '1996-04-15', 'Never married',
                        165, 'Chennai', 'College', 'Engineer', 'APPROVED')
                """).param("id", id).param("account", account).update();
        return id;
    }

    private MockHttpSession session(UUID account) {
        var session = new MockHttpSession(context.getServletContext());
        var auth = UsernamePasswordAuthenticationToken.authenticated(
                account.toString(), null, List.of(new SimpleGrantedAuthority("ROLE_MEMBER")));
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, new SecurityContextImpl(auth));
        return session;
    }

    private int count(String table, String column, UUID id) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE " + column + " = :id")
                .param("id", id).query(Integer.class).single();
    }
}
