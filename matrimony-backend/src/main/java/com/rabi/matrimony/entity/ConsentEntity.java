package com.rabi.matrimony.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "consents")
public class ConsentEntity {

    @Id
    private UUID accountId;

    private String consentVersion;
    private boolean consentAccepted;
    private boolean marriageIntentConfirmed;

    protected ConsentEntity() {}

    public ConsentEntity(UUID accountId, String consentVersion) {
        this.accountId = accountId;
        this.consentVersion = consentVersion;
        this.consentAccepted = true;
        this.marriageIntentConfirmed = true;
    }
}
