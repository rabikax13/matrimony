package com.rabi.matrimony.service;

import com.rabi.matrimony.dto.request.ChatMessageRequest;
import com.rabi.matrimony.controller.ChatController;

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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest(properties = "app.payments.mode=demo")
@Transactional
class ChatIntegrationTest {

    @Autowired WebApplicationContext context;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void onlyTheActiveApprovedParticipantsOfAnAcceptedInterestCanChat() throws Exception {
        var first = member("First Member");
        var second = member("Second Member");
        var outsider = member("Third Member");
        UUID accepted = interest(first, second, "ACCEPTED");
        UUID pending = interest(first, outsider, "PENDING");
        UUID declined = interest(second, outsider, "DECLINED");
        String acceptedPath = path(accepted);

        mvc.perform(get(ChatController.PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(ChatController.PATH).with(user(first.account().toString()).roles("ADMIN")))
                .andExpect(status().isForbidden());
        mvc.perform(get(ChatController.PATH).with(first.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(accepted.toString()));
        mvc.perform(get(acceptedPath).with(outsider.session())).andExpect(status().isNotFound());
        mvc.perform(get(path(pending)).with(first.session())).andExpect(status().isNotFound());
        mvc.perform(get(path(declined)).with(outsider.session())).andExpect(status().isNotFound());
        mvc.perform(post(acceptedPath).with(first.session()).contentType(MediaType.APPLICATION_JSON)
                .content(draft(UUID.randomUUID(), "Hello"))).andExpect(status().isForbidden());
        mvc.perform(post(acceptedPath).with(outsider.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(draft(UUID.randomUUID(), "Hello"))).andExpect(status().isNotFound());
        mvc.perform(get(acceptedPath).with(second.session())).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.room.otherName").value("First Member"));

        jdbc.sql("UPDATE accounts SET status = 'PENDING' WHERE id = :id").param("id", second.account()).update();
        mvc.perform(get(acceptedPath).with(first.session())).andExpect(status().isNotFound());
        mvc.perform(get(ChatController.PATH).with(first.session())).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void filtersEveryWriteAndDeduplicatesAcceptedMessageRetries() throws Exception {
        var first = member("First Member");
        var second = member("Second Member");
        UUID chatId = interest(first, second, "ACCEPTED");
        String path = path(chatId);
        for (String blocked : List.of("Call 98765 43210", "௯ ௮ ௭ ௬ ௫ ௪ ௩ ௨ ௧ ௦",
                "nine eight seven six five four three two one zero", "person@example.test",
                "See https://example.test", "DM @matrimony_test")) {
            mvc.perform(post(path).with(first.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(draft(UUID.randomUUID(), blocked)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CHAT_CONTACT_BLOCKED"));
        }
        for (String invalid : List.of("  ", "a".repeat(1001), "hello" + (char) 0)) {
            mvc.perform(post(path).with(first.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(draft(UUID.randomUUID(), invalid)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CHAT_MESSAGE_INVALID"));
        }

        UUID messageId = UUID.randomUUID();
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(path).with(first.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(draft(messageId, "Hello, would you like to chat?")))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(messageId.toString()))
                    .andExpect(jsonPath("$.senderProfileId").value(first.profile().toString()));
        }
        mvc.perform(post(path).with(second.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(draft(messageId, "Hello, would you like to chat?"))).andExpect(status().isConflict());
        mvc.perform(get(path).with(second.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(1))
                .andExpect(jsonPath("$.messages[0].text").value("Hello, would you like to chat?"));
        assertEquals(1, jdbc.sql("SELECT count(*) FROM chat_messages WHERE interest_id = :id")
                .param("id", chatId).query(Integer.class).single());
    }

    @Test
    void pagesHistoryWithinItsOwnConversation() throws Exception {
        var first = member("First Member");
        var second = member("Second Member");
        var outsider = member("Third Member");
        UUID chat = interest(first, second, "ACCEPTED");
        UUID separate = interest(first, outsider, "ACCEPTED");
        UUID foreignMessage = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO chat_messages (id, interest_id, sender_profile_id, message_text, created_at)
                SELECT gen_random_uuid(), :chat, :sender, 'Message ' || n, CURRENT_TIMESTAMP + n * INTERVAL '1 second'
                FROM generate_series(1, 52) AS n
                """).param("chat", chat).param("sender", first.profile()).update();
        jdbc.sql("INSERT INTO chat_messages (id, interest_id, sender_profile_id, message_text) VALUES (:id, :chat, :sender, 'Separate')")
                .param("id", foreignMessage).param("chat", separate).param("sender", first.profile()).update();

        var recent = mvc.perform(get(path(chat)).with(second.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(50))
                .andExpect(jsonPath("$.messages[0].text").value("Message 3"))
                .andReturn().getResponse().getContentAsString();
        String cursor = json.readTree(recent).path("nextBefore").asString();
        mvc.perform(get(path(chat)).with(second.session()).param("before", cursor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(2))
                .andExpect(jsonPath("$.messages[0].text").value("Message 1"));
        mvc.perform(get(path(chat)).with(second.session()).param("before", foreignMessage.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.messages.length()").value(0));
    }

    private String path(UUID id) {
        return ChatController.PATH + "/" + id + "/messages";
    }

    private String draft(UUID id, String text) {
        return json.writeValueAsString(new ChatMessageRequest(id, text));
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

    private Member member(String name) {
        UUID account = UUID.randomUUID();
        UUID profile = UUID.randomUUID();
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, 'MEMBER', 'ACTIVE')")
                .param("id", account).update();
        jdbc.sql("""
                INSERT INTO profiles (id, account_id, full_name, gender, date_of_birth, marital_status,
                                      height_cm, city, education, occupation, approval_status)
                VALUES (:id, :account, :name, 'FEMALE', '1996-04-15', 'Never married',
                        165, 'Chennai', 'Bachelor''s', 'Engineer', 'APPROVED')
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
