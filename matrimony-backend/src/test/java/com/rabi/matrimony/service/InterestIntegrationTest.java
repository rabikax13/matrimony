package com.rabi.matrimony.service;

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

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest
@Transactional
class InterestIntegrationTest {

    @Autowired WebApplicationContext context;
    @Autowired JdbcClient jdbc;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void sendsOnceAndOnlyTheReceiverCanAccept() throws Exception {
        var sender = member("Sender Profile", "APPROVED", "ACTIVE");
        var receiver = member("Receiver Profile", "APPROVED", "ACTIVE");
        var other = member("Other Profile", "APPROVED", "ACTIVE");
        var draft = member("Draft Profile", "DRAFT", "ACTIVE");
        var inactive = member("Inactive Profile", "APPROVED", "PENDING");

        mvc.perform(get("/api/interests/received")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/interests/sent").with(user(other.account().toString()).roles("ADMIN")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/interests/sent").with(draft.session()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PROFILE_APPROVAL_REQUIRED"));
        mvc.perform(post("/api/interests").with(sender.session()).contentType(MediaType.APPLICATION_JSON)
                .content(target(receiver.profile()))).andExpect(status().isForbidden());
        mvc.perform(post("/api/interests").with(sender.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(target(sender.profile()))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SELF_INTEREST"));
        mvc.perform(post("/api/interests").with(sender.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(target(inactive.profile()))).andExpect(status().isNotFound());
        mvc.perform(post("/api/interests").with(sender.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(target(draft.profile()))).andExpect(status().isNotFound());

        UUID id = send(sender, receiver);
        mvc.perform(post("/api/interests").with(sender.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(target(receiver.profile()))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INTEREST_EXISTS"));
        mvc.perform(post("/api/interests").with(receiver.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(target(sender.profile()))).andExpect(status().isConflict());
        mvc.perform(get("/api/interests/sent").with(sender.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].profileId").value(receiver.profile().toString()))
                .andExpect(jsonPath("$[0].status").value("PENDING"));
        mvc.perform(get("/api/interests/received").with(receiver.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fullName").value("Sender Profile"));
        mvc.perform(get("/api/interests/received").with(other.session())).andExpect(content().json("[]"));
        mvc.perform(get("/api/profiles/" + sender.profile()).with(receiver.session()))
                .andExpect(jsonPath("$.interest.outgoing").value(false));

        String answer = "{\"status\":\"ACCEPTED\"}";
        mvc.perform(patch("/api/interests/" + id).with(sender.session()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(answer)).andExpect(status().isNotFound());
        mvc.perform(patch("/api/interests/" + id).with(other.session()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(answer)).andExpect(status().isNotFound());
        mvc.perform(patch("/api/interests/" + id).with(receiver.session()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PENDING\"}")).andExpect(status().isBadRequest());
        mvc.perform(patch("/api/interests/" + id).with(receiver.session())
                .contentType(MediaType.APPLICATION_JSON).content(answer)).andExpect(status().isForbidden());
        mvc.perform(patch("/api/interests/" + id).with(receiver.session()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(answer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        mvc.perform(patch("/api/interests/" + id).with(receiver.session()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(answer)).andExpect(status().isConflict());
        mvc.perform(get("/api/interests/sent").with(sender.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("ACCEPTED"))
                .andExpect(jsonPath("$[0].respondedAt").exists());
    }

    @Test
    void declineIsFinalAndVisibleToBothMembers() throws Exception {
        var sender = member("Sender Profile", "APPROVED", "ACTIVE");
        var receiver = member("Receiver Profile", "APPROVED", "ACTIVE");
        UUID id = send(sender, receiver);
        mvc.perform(patch("/api/interests/" + id).with(receiver.session()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DECLINED\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"));
        mvc.perform(get("/api/profiles/" + receiver.profile()).with(sender.session()))
                .andExpect(jsonPath("$.interest.status").value("DECLINED"));
        mvc.perform(get("/api/interests/received").with(receiver.session()))
                .andExpect(jsonPath("$[0].status").value("DECLINED"));
        mvc.perform(post("/api/interests").with(sender.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(target(receiver.profile()))).andExpect(status().isConflict());
    }

    @Test
    void profileDetailsExposeMemberFieldsAndViewerMatchScore() throws Exception {
        var viewer = member("Viewer Profile", "APPROVED", "ACTIVE");
        var candidate = member("Visible Profile", "APPROVED", "ACTIVE");
        var draft = member("Draft Profile", "DRAFT", "ACTIVE");
        var inactive = member("Inactive Profile", "APPROVED", "PENDING");
        jdbc.sql("""
                INSERT INTO partner_preferences (id, profile_id, preferred_city)
                VALUES (:id, :profile, 'chennai')
                """).param("id", UUID.randomUUID()).param("profile", viewer.profile()).update();

        mvc.perform(get("/api/profiles/" + candidate.profile())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/profiles/" + candidate.profile()).with(draft.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/profiles/" + viewer.profile()).with(viewer.session())).andExpect(status().isNotFound());
        mvc.perform(get("/api/profiles/" + draft.profile()).with(viewer.session())).andExpect(status().isNotFound());
        mvc.perform(get("/api/profiles/" + inactive.profile()).with(viewer.session())).andExpect(status().isNotFound());
        mvc.perform(get("/api/profiles/" + candidate.profile()).with(viewer.session())).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.profile.fullName").value("Visible Profile"))
                .andExpect(jsonPath("$.profile.matchScore").value(100))
                .andExpect(jsonPath("$.aboutMe").value("I enjoy gardening."))
                .andExpect(jsonPath("$.profile.dateOfBirth").doesNotExist())
                .andExpect(jsonPath("$.profile.annualIncome").doesNotExist())
                .andExpect(jsonPath("$.profile.accountId").doesNotExist())
                .andExpect(jsonPath("$.profile.email").doesNotExist())
                .andExpect(jsonPath("$.profile.contactNumber").doesNotExist());
    }

    private UUID send(Member sender, Member receiver) throws Exception {
        var result = mvc.perform(post("/api/interests").with(sender.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(target(receiver.profile())))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING")).andReturn();
        return UUID.fromString(JsonMapper.builder().build().readTree(result.getResponse().getContentAsString())
                .path("id").asString());
    }

    private static String target(UUID profile) {
        return "{\"profileId\":\"" + profile + "\"}";
    }

    private Member member(String name, String approval, String status) {
        UUID account = UUID.randomUUID();
        UUID profile = UUID.randomUUID();
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, 'MEMBER', :status)")
                .param("id", account).param("status", status).update();
        jdbc.sql("""
                INSERT INTO profiles (id, account_id, full_name, gender, date_of_birth, marital_status,
                                      height_cm, city, education, occupation, approval_status, about_me)
                VALUES (:id, :account, :name, 'FEMALE', '1996-04-15', 'Never married',
                        165, 'Chennai', 'Bachelor''s', 'Engineer', :approval, 'I enjoy gardening.')
                """).param("id", profile).param("account", account).param("name", name).param("approval", approval).update();
        return new Member(account, profile);
    }

    private record Member(UUID account, UUID profile) {
        RequestPostProcessor session() {
            return user(account.toString()).roles("MEMBER");
        }
    }
}
