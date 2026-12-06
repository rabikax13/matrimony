package com.rabi.matrimony.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "mobile_auth_challenges")
public class MobileOtpEntity extends OtpChallengeEntity {

    private String purpose;

    protected MobileOtpEntity() {}

    public MobileOtpEntity(UUID accountId) {
        super(accountId);
    }

    public boolean forPurpose(String purpose) { return this.purpose.equals(purpose); }

    public void issue(String purpose, String proof, OffsetDateTime expiresAt, OffsetDateTime resendAfter, int attempts) {
        this.purpose = purpose;
        updateProof(proof, expiresAt, resendAfter, attempts);
    }
}
