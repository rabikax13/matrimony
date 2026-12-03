package com.rabi.matrimony;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
class DiscoveryRateLimiter {

    private final JdbcClient jdbc;
    private final int searches;
    private final int profileViews;

    DiscoveryRateLimiter(JdbcClient jdbc,
            @Value("${app.discovery.rate-limit.search-per-minute}") int searches,
            @Value("${app.discovery.rate-limit.profile-views-per-minute}") int profileViews) {
        if (searches < 1 || profileViews < 1) {
            throw new IllegalArgumentException("Discovery rate limits must be positive");
        }
        this.jdbc = jdbc;
        this.searches = searches;
        this.profileViews = profileViews;
    }

    void consume(UUID account, Action action) {
        int maximum = action == Action.SEARCH ? searches : profileViews;
        var allowed = jdbc.sql("""
                INSERT INTO discovery_rate_limits AS bucket (account_id, action, expires_at, request_count)
                VALUES (:account, :action, statement_timestamp() + INTERVAL '1 minute', 1)
                ON CONFLICT (account_id, action) DO UPDATE SET
                    expires_at = CASE WHEN bucket.expires_at <= statement_timestamp()
                                      THEN EXCLUDED.expires_at ELSE bucket.expires_at END,
                    request_count = CASE WHEN bucket.expires_at <= statement_timestamp()
                                         THEN 1 ELSE bucket.request_count + 1 END
                WHERE bucket.expires_at <= statement_timestamp() OR bucket.request_count < :maximum
                RETURNING request_count
                """).param("account", account).param("action", action.name()).param("maximum", maximum)
                .query(Integer.class).optional();
        if (allowed.isEmpty()) {
            long retryAfter = jdbc.sql("""
                    SELECT GREATEST(1, CEIL(EXTRACT(EPOCH FROM expires_at - statement_timestamp())))::bigint
                    FROM discovery_rate_limits
                    WHERE account_id = :account AND action = :action AND request_count >= :maximum
                    """).param("account", account).param("action", action.name()).param("maximum", maximum)
                    .query(Long.class).optional().orElse(1L);
            throw new RateLimitExceeded(retryAfter);
        }
    }

    enum Action { SEARCH, PROFILE_VIEW }
}
