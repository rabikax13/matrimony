package com.rabi.matrimony.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "admin_login_challenges")
public class AdminLoginChallengeEntity {

    @Id
    private String tokenHash;

    private UUID accountId;
    private Instant expiresAt;
    private int attempts;

    protected AdminLoginChallengeEntity() {}

    public AdminLoginChallengeEntity(String tokenHash, UUID accountId, Instant expiresAt) {
        this.tokenHash = tokenHash;
        this.accountId = accountId;
        this.expiresAt = expiresAt;
    }

    public UUID accountId() { return accountId; }

    public boolean available(Instant now) {
        return attempts < 5 && now.isBefore(expiresAt);
    }

    public void recordAttempt() { attempts++; }
}
