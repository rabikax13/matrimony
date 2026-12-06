package com.rabi.matrimony.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "identity_erasure_queue")
public class IdentityErasureEntity {

    @Id
    private UUID sessionId;

    private Instant nextAttemptAt;

    protected IdentityErasureEntity() {}

    public UUID sessionId() { return sessionId; }

    public void retryAt(Instant time) { nextAttemptAt = time; }
}
