package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.PartnerPreferencesEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PartnerPreferencesRepository extends JpaRepository<PartnerPreferencesEntity, UUID> {

    Optional<PartnerPreferencesEntity> findByProfileAccountId(UUID accountId);

    Optional<PartnerPreferencesEntity> findByProfileId(UUID profileId);
}
