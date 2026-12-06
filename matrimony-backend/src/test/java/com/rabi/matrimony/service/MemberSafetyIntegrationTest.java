package com.rabi.matrimony.service;

import com.rabi.matrimony.dto.request.ChatMessageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest(properties = "app.payments.mode=demo")
@Transactional
class MemberSafetyIntegrationTest {

    @Autowired WebApplicationContext context;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void blockHidesBothMembersAndClosesAccessToTheirAcceptedChat() throws Exception {
        var first = member("Blocker");
        var second = member("Blocked");
        var third = member("Unrelated Member");
        UUID chat = interest(first, second, "ACCEPTED");
        String history = "/api/chats/" + chat + "/messages";
        String draft = json.writeValueAsString(new ChatMessageRequest(UUID.randomUUID(), "Hello there"));
        mvc.perform(post(history).with(first.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(draft)).andExpect(status().isCreated());

        mvc.perform(get("/api/search").with(first.session()).param("city", "Safety Test City"))
                .andExpect(jsonPath("$.profiles[*].id", hasItem(second.profile().toString())));
        mvc.perform(get("/api/interests/sent").with(first.session()))
                .andExpect(jsonPath("$[*].id", hasItem(chat.toString())));
        mvc.perform(get("/api/chats").with(second.session()))
                .andExpect(jsonPath("$[*].id", hasItem(chat.toString())));

        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/blocks").with(first.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(target(second))).andExpect(status().isNoContent());
        }

        for (var viewer : List.of(first, second)) {
            var other = viewer.equals(first) ? second : first;
            mvc.perform(get("/api/search").with(viewer.session()).param("city", "Safety Test City"))
                    .andExpect(jsonPath("$.profiles[*].id", not(hasItem(other.profile().toString()))))
                    .andExpect(jsonPath("$.profiles[*].id", hasItem(third.profile().toString())));
            mvc.perform(get("/api/profiles/" + other.profile()).with(viewer.session())).andExpect(status().isNotFound());
            mvc.perform(get("/api/interests/sent").with(viewer.session()))
                    .andExpect(jsonPath("$[*].id", not(hasItem(chat.toString()))));
            mvc.perform(get("/api/interests/received").with(viewer.session()))
                    .andExpect(jsonPath("$[*].id", not(hasItem(chat.toString()))));
            mvc.perform(get("/api/chats").with(viewer.session())).andExpect(jsonPath("$[*].id", not(hasItem(chat.toString()))));
            mvc.perform(get(history).with(viewer.session())).andExpect(status().isNotFound());
            mvc.perform(post(history).with(viewer.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(draft)).andExpect(status().isNotFound());
            mvc.perform(post("/api/interests").with(viewer.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(target(other))).andExpect(status().isNotFound());
        }
        assertEquals(1, jdbc.sql("SELECT count(*) FROM chat_messages WHERE interest_id = :id").param("id", chat)
                .query(Integer.class).single());
    }

    @Test
    void blockPreventsRespondingToAPreviouslyVisiblePendingInterest() throws Exception {
        var sender = member("Pending Sender");
        var receiver = member("Pending Receiver");
        UUID pending = interest(sender, receiver, "PENDING");
        mvc.perform(post("/api/blocks").with(receiver.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(target(sender))).andExpect(status().isNoContent());
        mvc.perform(patch("/api/interests/" + pending).with(receiver.session()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isNotFound());
        assertEquals("PENDING", jdbc.sql("SELECT status FROM interests WHERE id = :id").param("id", pending)
                .query(String.class).single());
    }

    @Test
    void rejectsSelfActionsAndInvalidReports() throws Exception {
        var member = member("Reporter");
        var other = member("Recipient");
        mvc.perform(post("/api/blocks").with(member.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(target(member))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SAFETY_SELF_ACTION"));
        mvc.perform(post("/api/reports").with(member.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(report(member, "Self report"))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/reports").with(member.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(target(other))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/reports").with(member.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(report(other, "x".repeat(1001)))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/blocks").with(member.session()).contentType(MediaType.APPLICATION_JSON)
                .content(target(other))).andExpect(status().isForbidden());
    }

    @Test
    void adminCanReadAndReviewOnceWhileReportAndBlockStayIndependent() throws Exception {
        var reporter = member("Reporter");
        var reported = member("Reported");
        UUID adminId = account("ADMIN");
        var admin = user(adminId.toString()).roles("ADMIN");
        String body = report(reported, "Please review this fake report.");
        mvc.perform(post("/api/reports").with(reporter.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isCreated());
        mvc.perform(post("/api/reports").with(reporter.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REPORT_ALREADY_OPEN"));
        mvc.perform(get("/api/profiles/" + reported.profile()).with(reporter.session())).andExpect(status().isOk());
        mvc.perform(post("/api/blocks").with(reporter.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(target(reported))).andExpect(status().isNoContent());

        UUID id = jdbc.sql("SELECT id FROM reports WHERE reporter_profile_id = :reporter").param("reporter", reporter.profile())
                .query(UUID.class).single();
        String path = "/api/admin/reports/" + id;
        mvc.perform(get("/api/admin/reports")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/reports").with(reporter.session())).andExpect(status().isForbidden());
        mvc.perform(get(path).with(reported.session())).andExpect(status().isForbidden());
        mvc.perform(patch(path).with(reporter.session()).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/reports").with(admin)).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[*].id", hasItem(id.toString())));
        mvc.perform(get(path).with(admin)).andExpect(jsonPath("$.description").value("Please review this fake report."))
                .andExpect(jsonPath("$.reason").value("HARASSMENT"))
                .andExpect(jsonPath("$.reporterName").value("Reporter"))
                .andExpect(jsonPath("$.reportedName").value("Reported"));
        for (int i = 0; i < 2; i++) {
            mvc.perform(patch(path).with(admin).with(csrf())).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("REVIEWED"))
                    .andExpect(jsonPath("$.reviewedBy").value(adminId.toString()));
        }
        mvc.perform(get("/api/admin/reports").with(admin)).andExpect(jsonPath("$[*].id", not(hasItem(id.toString()))));
        mvc.perform(get("/api/admin/reports").with(admin).param("status", "REVIEWED"))
                .andExpect(jsonPath("$[*].id", hasItem(id.toString())));
        assertEquals(1, jdbc.sql("SELECT count(*) FROM admin_audit_log WHERE target_id = :id AND action = 'MEMBER_REPORT_REVIEWED'")
                .param("id", id).query(Integer.class).single());
    }

    private String target(Member member) {
        return json.writeValueAsString(Map.of("profileId", member.profile()));
    }

    private String report(Member member, String description) {
        return json.writeValueAsString(Map.of("profileId", member.profile(), "reason", "HARASSMENT", "description", description));
    }

    private UUID interest(Member sender, Member receiver, String status) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO interests (id, sender_profile_id, receiver_profile_id, status, responded_at)
                VALUES (:id, :sender, :receiver, :status, CASE WHEN :status = 'PENDING' THEN NULL ELSE CURRENT_TIMESTAMP END)
                """).param("id", id).param("sender", sender.profile()).param("receiver", receiver.profile())
                .param("status", status).update();
        return id;
    }

    private UUID account(String role) {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, :role, 'ACTIVE')")
                .param("id", id).param("role", role).update();
        return id;
    }

    private Member member(String name) {
        UUID account = account("MEMBER");
        UUID profile = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO profiles (id, account_id, full_name, gender, date_of_birth, marital_status,
                                      height_cm, city, education, occupation, approval_status)
                VALUES (:id, :account, :name, 'FEMALE', '1996-04-15', 'Never married',
                        165, 'Safety Test City', 'College', 'Engineer', 'APPROVED')
                """).param("id", profile).param("account", account).param("name", name).update();
        jdbc.sql("""
                INSERT INTO billing_orders (id, account_id, provider, state, place_of_supply, subtotal_paise, cgst_paise,
                    sgst_paise, igst_paise, checkout_expires_at, paid_at, access_until)
                VALUES (:id, :account, 'DEMO', 'PAID', 'TAMIL_NADU', 29900, 2691, 2691, 0, now(), now(), now() + interval '1 day')
                """).param("id", UUID.randomUUID()).param("account", account).update();
        return new Member(account, profile);
    }

    private record Member(UUID account, UUID profile) {
        RequestPostProcessor session() {
            return user(account.toString()).roles("MEMBER");
        }
    }
}
