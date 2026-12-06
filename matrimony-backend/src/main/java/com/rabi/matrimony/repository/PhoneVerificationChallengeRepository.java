package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.PhoneVerificationChallengeEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PhoneVerificationChallengeRepository extends JpaRepository<PhoneVerificationChallengeEntity, UUID> {}
