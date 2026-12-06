package com.rabi.matrimony.entity;

import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;

import java.time.OffsetDateTime;
import java.util.UUID;

@MappedSuperclass
public abstract class OtpChallengeEntity {

    @Id
    private UUID accountId;

    private String proof;
    private OffsetDateTime expiresAt;
    private OffsetDateTime resendAfter;
    private int failedAttempts;

    protected OtpChallengeEntity() {}

    protected OtpChallengeEntity(UUID accountId) {
        this.accountId = accountId;
    }

    protected void updateProof(String proof, OffsetDateTime expiresAt, OffsetDateTime resendAfter, int failedAttempts) {
        this.proof = proof;
        this.expiresAt = expiresAt;
        this.resendAfter = resendAfter;
        this.failedAttempts = failedAttempts;
    }

    public String proof() { return proof; }

    public OffsetDateTime expiresAt() { return expiresAt; }

    public OffsetDateTime resendAfter() { return resendAfter; }

    public int failedAttempts() { return failedAttempts; }

    public void recordFailure() { failedAttempts++; }
}
