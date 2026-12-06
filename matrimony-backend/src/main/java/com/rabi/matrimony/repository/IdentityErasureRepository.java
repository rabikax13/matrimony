package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.IdentityErasureEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface IdentityErasureRepository extends JpaRepository<IdentityErasureEntity, UUID> {

    @Query(value = """
            SELECT session_id, next_attempt_at FROM identity_erasure_queue WHERE next_attempt_at <= now()
            ORDER BY next_attempt_at, session_id LIMIT 1 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<IdentityErasureEntity> lockNextDue();
}
