package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.constants.DiscoveryAction;
import com.rabi.matrimony.exception.RateLimitExceeded;
import com.rabi.matrimony.repository.NativeQueries;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static com.rabi.matrimony.repository.NativeQueries.params;

@Service
public class DiscoveryRateLimiter {

    private final NativeQueries queries;
    private final int searches;
    private final int profileViews;

    DiscoveryRateLimiter(NativeQueries queries,
            @Value("${app.discovery.rate-limit.search-per-minute}") int searches,
            @Value("${app.discovery.rate-limit.profile-views-per-minute}") int profileViews) {
        if (searches < 1 || profileViews < 1) {
            throw new IllegalArgumentException("Discovery rate limits must be positive");
        }
        this.queries = queries;
        this.searches = searches;
        this.profileViews = profileViews;
    }

    @Transactional(noRollbackFor = RateLimitExceeded.class)
    public void consume(DiscoveryAction action) {
        consume(SecurityUtil.getCurrentAccountId(), action);
    }

    @Transactional(noRollbackFor = RateLimitExceeded.class)
    public void consume(UUID account, DiscoveryAction action) {
        int maximum = action == DiscoveryAction.SEARCH ? searches : profileViews;
        var allowed = queries.one(Integer.class, """
                INSERT INTO discovery_rate_limits AS bucket (account_id, action, expires_at, request_count)
                VALUES (:account, :action, statement_timestamp() + INTERVAL '1 minute', 1)
                ON CONFLICT (account_id, action) DO UPDATE SET
                    expires_at = CASE WHEN bucket.expires_at <= statement_timestamp()
                                      THEN EXCLUDED.expires_at ELSE bucket.expires_at END,
                    request_count = CASE WHEN bucket.expires_at <= statement_timestamp()
                                         THEN 1 ELSE bucket.request_count + 1 END
                WHERE bucket.expires_at <= statement_timestamp() OR bucket.request_count < :maximum
                RETURNING request_count
                """, params("account", account, "action", action.name(), "maximum", maximum));
        if (allowed.isEmpty()) {
            long retryAfter = queries.one(Long.class, """
                    SELECT CAST(GREATEST(1, CEIL(EXTRACT(EPOCH FROM expires_at - statement_timestamp()))) AS bigint)
                    FROM discovery_rate_limits
                    WHERE account_id = :account AND action = :action AND request_count >= :maximum
                    """, params("account", account, "action", action.name(), "maximum", maximum)).orElse(1L);
            throw new RateLimitExceeded(retryAfter);
        }
    }

}
