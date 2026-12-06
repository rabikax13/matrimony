package com.rabi.matrimony.entity;

import com.rabi.matrimony.constants.AccountRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.ColumnTransformer;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "accounts")
public class AccountEntity {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    private AccountRole role;

    private String status;

    @Column(name = "signup_ip", columnDefinition = "inet", updatable = false)
    @ColumnTransformer(read = "host(signup_ip)", write = "cast(? as inet)")
    private String signupIp;

    private boolean phoneVerificationRequired;
    private OffsetDateTime phoneVerifiedAt;
    private String phoneVerificationMethod;

    protected AccountEntity() {}

    public AccountEntity(UUID id, String signupIp) {
        this.id = id;
        this.signupIp = signupIp;
        this.role = AccountRole.MEMBER;
        this.status = "PENDING";
    }

    public UUID id() { return id; }

    public AccountRole role() { return role; }

    public boolean active() { return "ACTIVE".equals(status); }

    public boolean phoneVerificationRequired() { return phoneVerificationRequired; }

    public boolean phoneVerified(boolean demo) {
        return phoneVerifiedAt != null && (demo || !demoPhone());
    }

    public boolean demoPhone() { return "DEMO".equals(phoneVerificationMethod); }

    public boolean phonePending(boolean demo) {
        return role == AccountRole.MEMBER && phoneVerificationRequired && !phoneVerified(demo);
    }

    public void activate() { status = "ACTIVE"; }

    public void verifyPhone(String method, OffsetDateTime verifiedAt) {
        phoneVerificationMethod = method;
        phoneVerifiedAt = verifiedAt;
    }
}
