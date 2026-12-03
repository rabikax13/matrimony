package com.rabi.matrimony;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Component
class PhotoErasureQueue {

    private static final Logger log = LoggerFactory.getLogger(PhotoErasureQueue.class);

    private final JdbcClient jdbc;
    private final PhotoObjectStorage storage;

    PhotoErasureQueue(JdbcClient jdbc, PhotoObjectStorage storage) {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void removeNext() {
        var due = jdbc.sql("""
                SELECT profile_id FROM photo_erasure_queue WHERE next_attempt_at <= CURRENT_TIMESTAMP
                ORDER BY next_attempt_at, profile_id LIMIT 1 FOR UPDATE SKIP LOCKED
                """).query(UUID.class).optional();
        if (due.isEmpty()) {
            return;
        }

        UUID profileId = due.get();
        boolean complete;
        try {
            complete = storage.eraseBatch("profiles/" + profileId + "/");
        } catch (PhotoUploadException e) {
            jdbc.sql("""
                    UPDATE photo_erasure_queue SET next_attempt_at = clock_timestamp() + INTERVAL '1 minute'
                    WHERE profile_id = :profile
                    """).param("profile", profileId).update();
            log.warn("Photo erasure will retry after object storage becomes available.");
            return;
        }
        if (complete) {
            jdbc.sql("DELETE FROM photo_erasure_queue WHERE profile_id = :profile").param("profile", profileId).update();
        } else {
            jdbc.sql("UPDATE photo_erasure_queue SET next_attempt_at = clock_timestamp() WHERE profile_id = :profile")
                    .param("profile", profileId).update();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class Scheduling {}
}
