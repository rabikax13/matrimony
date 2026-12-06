package com.rabi.matrimony.service;

import com.rabi.matrimony.exception.TrustFailure;
import com.rabi.matrimony.integration.VerificationProviders;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.rabi.matrimony.repository.IdentityErasureRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Component
class IdentityErasureQueue {

    private static final Logger log = LoggerFactory.getLogger(IdentityErasureQueue.class);
    private final IdentityErasureRepository queue;
    private final VerificationProviders providers;

    IdentityErasureQueue(IdentityErasureRepository queue, VerificationProviders providers) {
        this.queue = queue;
        this.providers = providers;
    }

    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void removeNext() {
        var due = queue.lockNextDue();
        if (due.isEmpty()) return;

        var entry = due.get();
        try {
            providers.eraseIdentity(entry.sessionId());
        } catch (TrustFailure failure) {
            entry.retryAt(Instant.now().plusSeconds(60));
            log.warn("Identity erasure will retry after the verification provider becomes available.");
            return;
        }
        queue.delete(entry);
    }
}
