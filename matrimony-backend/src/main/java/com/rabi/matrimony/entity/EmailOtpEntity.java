package com.rabi.matrimony.entity;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "email_otps")
@AttributeOverride(name = "proof", column = @Column(name = "code_hash"))
public class EmailOtpEntity extends OtpChallengeEntity {

    private String purpose;

    protected EmailOtpEntity() {}

    public EmailOtpEntity(UUID accountId) {
        super(accountId);
    }

    public boolean forPurpose(String purpose) { return this.purpose.equals(purpose); }

    public void issue(String purpose, String hash, OffsetDateTime expiresAt, OffsetDateTime resendAfter) {
        this.purpose = purpose;
        updateProof(hash, expiresAt, resendAfter, 0);
    }
}
