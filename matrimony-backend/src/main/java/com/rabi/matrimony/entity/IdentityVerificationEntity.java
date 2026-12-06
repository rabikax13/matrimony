package com.rabi.matrimony.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "identity_verifications")
public class IdentityVerificationEntity {

    @Id
    private UUID id;

    private UUID accountId;
    private UUID providerSessionId;
    private String status;
    private String consentVersion;
    private OffsetDateTime consentedAt;
    private OffsetDateTime decidedAt;

    protected IdentityVerificationEntity() {}

    public IdentityVerificationEntity(UUID id, UUID accountId, UUID providerSessionId, String status,
                                      String consentVersion, OffsetDateTime now) {
        this.id = id;
        this.accountId = accountId;
        this.providerSessionId = providerSessionId;
        this.status = status;
        this.consentVersion = consentVersion;
        this.consentedAt = now;
        if (!"PENDING".equals(status)) this.decidedAt = now;
    }

    public UUID id() { return id; }

    public UUID providerSessionId() { return providerSessionId; }

    public String status() { return status; }

    public OffsetDateTime consentedAt() { return consentedAt; }

    public void decide(String status, OffsetDateTime now) {
        this.status = status;
        this.decidedAt = now;
    }
}
