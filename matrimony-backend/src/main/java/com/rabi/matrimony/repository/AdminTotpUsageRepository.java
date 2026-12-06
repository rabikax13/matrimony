package com.rabi.matrimony.repository;

import com.rabi.matrimony.entity.AdminTotpUsageEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

public interface AdminTotpUsageRepository extends JpaRepository<AdminTotpUsageEntity, UUID> {

    @Modifying
    @Query(value = """
            INSERT INTO admin_totp_usage (account_id, last_used_step) VALUES (:id, :step)
            ON CONFLICT (account_id) DO UPDATE SET last_used_step = EXCLUDED.last_used_step
            WHERE admin_totp_usage.last_used_step < EXCLUDED.last_used_step
            """, nativeQuery = true)
    int markUsed(UUID id, long step);
}
