package com.rabi.matrimony;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
class AdminAudit {

    private final JdbcClient jdbc;

    AdminAudit(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    boolean isActiveAdmin(UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM accounts WHERE id = :id AND role = 'ADMIN' AND status = 'ACTIVE')")
                .param("id", id).query(Boolean.class).single();
    }

    void requireAdmin(UUID id) {
        if (!isActiveAdmin(id)) {
            throw new ProfileService.ProfileFailure(HttpStatus.FORBIDDEN,
                    new ApiError("ADMIN_REQUIRED", "Administrator access is required.", Map.of()));
        }
    }

    void record(UUID adminId, String action, UUID targetId, String reason) {
        jdbc.sql("""
                INSERT INTO admin_audit_log (admin_account_id, action, target_id, reason)
                VALUES (:admin, :action, :target, :reason)
                """).param("admin", adminId).param("action", action).param("target", targetId)
                .param("reason", reason).update();
    }

    List<Entry> recent(UUID adminId) {
        requireAdmin(adminId);
        return jdbc.sql("""
                SELECT id, admin_account_id, action, target_id, reason, created_at
                FROM admin_audit_log ORDER BY id DESC LIMIT 100
                """).query(Entry.class).list();
    }

    record Entry(long id, UUID adminAccountId, String action, UUID targetId, String reason, OffsetDateTime createdAt) {
    }
}
