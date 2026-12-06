package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.MatchingSettingsEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface MatchingSettingsRepository extends JpaRepository<MatchingSettingsEntity, UUID> {

    @Query("""
            SELECT settings.birthStar AS birthStar, settings.birthPada AS birthPada,
                   settings.shareVisits AS shareVisits
            FROM MatchingSettingsEntity settings WHERE settings.profileId = :profile
            """)
    Optional<Values> findValues(UUID profile);

    interface Values {
        Short getBirthStar();
        Short getBirthPada();
        boolean getShareVisits();
    }
}
