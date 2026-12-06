package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.AdminLoginChallengeEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface AdminLoginChallengeRepository extends JpaRepository<AdminLoginChallengeEntity, String> {

    @Query("select c.accountId from AdminLoginChallengeEntity c where c.tokenHash = :hash")
    Optional<UUID> owner(String hash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from AdminLoginChallengeEntity c where c.tokenHash = :hash")
    Optional<AdminLoginChallengeEntity> lockByHash(String hash);

    @Modifying
    @Query("delete from AdminLoginChallengeEntity c where c.tokenHash = :hash")
    void remove(String hash);

    @Modifying
    @Query("delete from AdminLoginChallengeEntity c where c.expiresAt <= :now")
    void deleteExpired(Instant now);
}
