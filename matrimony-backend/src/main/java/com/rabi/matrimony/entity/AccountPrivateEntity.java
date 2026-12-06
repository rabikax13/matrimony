package com.rabi.matrimony.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

import java.util.UUID;

@Entity
@DynamicUpdate
@Table(name = "account_private")
public class AccountPrivateEntity {

    @Id
    private UUID accountId;

    private String emailEncrypted;
    private String emailHash;
    private String loginMobileEncrypted;
    private String loginMobileHash;
    private String loginMobileMethod;
    private String verifiedPhoneEncrypted;
    private String contactNumberEncrypted;

    protected AccountPrivateEntity() {}

    public String emailEncrypted() { return emailEncrypted; }

    public String loginMobileEncrypted() { return loginMobileEncrypted; }

    public String verifiedPhoneEncrypted() { return verifiedPhoneEncrypted; }

    public void setVerifiedPhoneEncrypted(String encrypted) {
        verifiedPhoneEncrypted = encrypted;
    }
}
