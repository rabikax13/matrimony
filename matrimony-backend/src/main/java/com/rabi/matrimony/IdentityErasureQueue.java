package com.rabi.matrimony;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Component
class IdentityErasureQueue {

    private static final Logger log = LoggerFactory.getLogger(IdentityErasureQueue.class);
    private final JdbcClient jdbc;
    private final VerificationProviders providers;

    IdentityErasureQueue(JdbcClient jdbc, VerificationProviders providers) {
        this.jdbc = jdbc;
        this.providers = providers;
    }

    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void removeNext() {
        var due = jdbc.sql("""
                SELECT session_id FROM identity_erasure_queue WHERE next_attempt_at <= now()
                ORDER BY next_attempt_at, session_id LIMIT 1 FOR UPDATE SKIP LOCKED
                """).query(UUID.class).optional();
        if (due.isEmpty()) return;
        UUID session = due.get();
        try {
            providers.eraseIdentity(session);
        } catch (TrustFailure failure) {
            jdbc.sql("""
                    UPDATE identity_erasure_queue SET next_attempt_at = clock_timestamp() + INTERVAL '1 minute'
                    WHERE session_id = :session
                    """).param("session", session).update();
            log.warn("Identity erasure will retry after the verification provider becomes available.");
            return;
        }
        jdbc.sql("DELETE FROM identity_erasure_queue WHERE session_id = :session").param("session", session).update();
    }
}
