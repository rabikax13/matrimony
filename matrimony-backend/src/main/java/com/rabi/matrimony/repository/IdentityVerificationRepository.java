package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.IdentityVerificationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface IdentityVerificationRepository extends JpaRepository<IdentityVerificationEntity, UUID> {

    Optional<IdentityVerificationEntity> findFirstByAccountIdOrderByConsentedAtDescIdDesc(UUID accountId);
}
