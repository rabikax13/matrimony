package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.AuthTokenRevocationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.UUID;

public interface AuthTokenRevocationRepository extends JpaRepository<AuthTokenRevocationEntity, UUID> {

    @Modifying
    @Query(value = """
            INSERT INTO auth_token_revocations (token_id, expires_at)
            VALUES (:tokenId, :expiresAt) ON CONFLICT (token_id) DO NOTHING
            """, nativeQuery = true)
    void revoke(UUID tokenId, Instant expiresAt);

    @Modifying
    @Query("delete from AuthTokenRevocationEntity r where r.expiresAt <= :now")
    void deleteExpired(Instant now);
}
