package com.rabi.matrimony.service;

import com.rabi.matrimony.constants.DiscoveryAction;

import com.rabi.matrimony.exception.RateLimitExceeded;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@SpringBootTest(properties = {"app.discovery.rate-limit.search-per-minute=2",
        "app.discovery.rate-limit.profile-views-per-minute=3"})
@Transactional
class DiscoveryRateLimitIntegrationTest {

    @Autowired WebApplicationContext context;
    @Autowired JdbcClient jdbc;
    @Autowired DiscoveryRateLimiter limits;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void budgetsAreSeparatePerAccountAndSurviveASecondSession() throws Exception {
        UUID viewer = account();
        UUID other = account();
        UUID viewerProfile = profile(viewer);
        UUID otherProfile = profile(other);

        var firstSession = user(viewer.toString()).roles("MEMBER");
        var secondSession = user(viewer.toString()).roles("MEMBER");
        mvc.perform(get("/api/search")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/search").with(firstSession)).andExpect(status().isOk());
        mvc.perform(get("/api/search").with(secondSession).param("size", "1")).andExpect(status().isOk());
        assertLimited(mvc.perform(get("/api/search").with(firstSession)));

        String detail = "/api/profiles/" + otherProfile;
        mvc.perform(get(detail).with(firstSession)).andExpect(status().isOk());
        mvc.perform(get("/api/profiles/" + UUID.randomUUID()).with(firstSession)).andExpect(status().isNotFound());
        mvc.perform(get(detail).with(secondSession)).andExpect(status().isOk());
        assertLimited(mvc.perform(get(detail).with(secondSession)));
        mvc.perform(get("/api/profiles/me").with(firstSession)).andExpect(status().isOk());

        var anotherAccount = user(other.toString()).roles("MEMBER");
        mvc.perform(get("/api/search").with(anotherAccount)).andExpect(status().isOk());
        mvc.perform(get("/api/profiles/" + viewerProfile).with(anotherAccount)).andExpect(status().isOk());

        expire(viewer, "SEARCH");
        mvc.perform(get("/api/search").with(secondSession)).andExpect(status().isOk());
        assertLimited(mvc.perform(get(detail).with(firstSession)));
        expire(viewer, "PROFILE_VIEW");
        mvc.perform(get(detail).with(secondSession)).andExpect(status().isOk());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentRequestsCannotSpendMoreThanTheBudget() throws Exception {
        UUID viewer = account();
        try (var workers = Executors.newFixedThreadPool(8)) {
            var results = new ArrayList<java.util.concurrent.Future<Boolean>>();
            for (int attempt = 0; attempt < 8; attempt++) {
                results.add(workers.submit(() -> {
                    try {
                        limits.consume(viewer, DiscoveryAction.SEARCH);
                        return true;
                    } catch (RateLimitExceeded blocked) {
                        assertTrue(blocked.retryAfter() > 0);
                        return false;
                    }
                }));
            }
            int accepted = 0;
            for (var result : results) {
                if (result.get()) accepted++;
            }
            assertEquals(2, accepted);
        } finally {
            jdbc.sql("DELETE FROM accounts WHERE id = :viewer").param("viewer", viewer).update();
        }
        assertEquals(0, jdbc.sql("SELECT count(*) FROM discovery_rate_limits WHERE account_id = :viewer")
                .param("viewer", viewer).query(Integer.class).single());
    }

    private void assertLimited(ResultActions result) throws Exception {
        var response = result.andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andReturn().getResponse();
        int seconds = Integer.parseInt(response.getHeader("Retry-After"));
        assertTrue(seconds >= 1 && seconds <= 60);
    }

    private void expire(UUID viewer, String action) {
        jdbc.sql("""
                UPDATE discovery_rate_limits SET expires_at = statement_timestamp() - INTERVAL '1 second'
                WHERE account_id = :viewer AND action = :action
                """).param("viewer", viewer).param("action", action).update();
    }

    private UUID account() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO accounts (id, role, status) VALUES (:id, 'MEMBER', 'ACTIVE')")
                .param("id", id).update();
        return id;
    }

    private UUID profile(UUID account) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO profiles (id, account_id, full_name, gender, date_of_birth, marital_status,
                                      height_cm, city, education, occupation, approval_status)
                VALUES (:id, :account, 'Rate Limit Demo', 'FEMALE', '1996-04-15', 'Never married',
                        165, 'Chennai', 'College', 'Engineer', 'APPROVED')
                """).param("id", id).param("account", account).update();
        return id;
    }
}
