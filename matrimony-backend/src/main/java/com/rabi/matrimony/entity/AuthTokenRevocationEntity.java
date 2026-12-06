package com.rabi.matrimony.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "auth_token_revocations")
public class AuthTokenRevocationEntity {

    @Id
    private UUID tokenId;

    private Instant expiresAt;

    protected AuthTokenRevocationEntity() {}
}
