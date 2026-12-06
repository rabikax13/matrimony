package com.rabi.matrimony.service;

import com.rabi.matrimony.exception.PhotoUploadException;
import com.rabi.matrimony.integration.PhotoObjectStorage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import com.rabi.matrimony.repository.NativeQueries;

import static com.rabi.matrimony.repository.NativeQueries.params;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Component
public class PhotoErasureQueue {

    private static final Logger log = LoggerFactory.getLogger(PhotoErasureQueue.class);

    private final NativeQueries queries;
    private final PhotoObjectStorage storage;

    PhotoErasureQueue(NativeQueries queries, PhotoObjectStorage storage) {
        this.queries = queries;
        this.storage = storage;
    }

    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void removeNext() {
        var due = queries.one(UUID.class, """
                SELECT profile_id FROM photo_erasure_queue WHERE next_attempt_at <= CURRENT_TIMESTAMP
                ORDER BY next_attempt_at, profile_id LIMIT 1 FOR UPDATE SKIP LOCKED
                """,
                params());
        if (due.isEmpty()) {
            return;
        }

        UUID profileId = due.get();
        boolean complete;
        try {
            complete = storage.eraseBatch("profiles/" + profileId + "/");
        } catch (PhotoUploadException e) {
            queries.update("""
                    UPDATE photo_erasure_queue SET next_attempt_at = clock_timestamp() + INTERVAL '1 minute'
                    WHERE profile_id = :profile
                    """,
                    params("profile", profileId));
            log.warn("Photo erasure will retry after object storage becomes available.");
            return;
        }
        if (complete) {
            queries.update("DELETE FROM photo_erasure_queue WHERE profile_id = :profile",
                    params("profile", profileId));
        } else {
            queries.update("UPDATE photo_erasure_queue SET next_attempt_at = clock_timestamp() WHERE profile_id = :profile",
                    params("profile", profileId));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class Scheduling {}
}
