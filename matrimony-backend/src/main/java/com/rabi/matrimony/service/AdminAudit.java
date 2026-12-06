package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.dto.response.AdminAuditEntry;

import com.rabi.matrimony.dto.response.ApiError;

import org.springframework.http.HttpStatus;
import com.rabi.matrimony.repository.NativeQueries;

import static com.rabi.matrimony.repository.NativeQueries.params;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class AdminAudit {

    private final NativeQueries queries;

    AdminAudit(NativeQueries queries) {
        this.queries = queries;
    }

    public boolean isActiveAdmin(UUID id) {
        return queries.one(Boolean.class, "SELECT EXISTS (SELECT 1 FROM accounts WHERE id = :id AND role = 'ADMIN' AND status = 'ACTIVE')",
                params("id", id)).orElseThrow();
    }

    public void requireAdmin(UUID id) {
        if (!isActiveAdmin(id)) {
            throw new ProfileService.ProfileFailure(HttpStatus.FORBIDDEN,
                    new ApiError("ADMIN_REQUIRED", "Administrator access is required.", Map.of()));
        }
    }

    @Transactional
    public void record(UUID adminId, String action, UUID targetId, String reason) {
        queries.update("""
                INSERT INTO admin_audit_log (admin_account_id, action, target_id, reason)
                VALUES (:admin, :action, :target, :reason)
                """,
                params("admin", adminId, "action", action, "target", targetId, "reason", reason));
    }

    public List<AdminAuditEntry> recent() {
        UUID adminId = SecurityUtil.getCurrentAccountId();
        requireAdmin(adminId);
        return queries.rows(AdminAuditEntry.class, """
                SELECT id, admin_account_id, action, target_id, reason, created_at
                FROM admin_audit_log ORDER BY id DESC LIMIT 100
                """,
                params());
    }


}
