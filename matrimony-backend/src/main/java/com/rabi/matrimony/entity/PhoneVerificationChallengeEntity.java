package com.rabi.matrimony.entity;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "phone_verification_challenges")
@AttributeOverride(name = "resendAfter", column = @Column(name = "resend_at"))
public class PhoneVerificationChallengeEntity extends OtpChallengeEntity {

    private String phoneEncrypted;
    private String method;

    protected PhoneVerificationChallengeEntity() {}

    public PhoneVerificationChallengeEntity(UUID accountId) {
        super(accountId);
    }

    public String phoneEncrypted() { return phoneEncrypted; }

    public String method() { return method; }

    public void issue(String phoneEncrypted, String method, String proof, OffsetDateTime expiresAt,
                      OffsetDateTime resendAfter, int attempts) {
        this.phoneEncrypted = phoneEncrypted;
        this.method = method;
        updateProof(proof, expiresAt, resendAfter, attempts);
    }
}
