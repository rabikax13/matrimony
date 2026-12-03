package com.rabi.matrimony;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
class AdminReportService {

    private static final String REPORTS = """
            SELECT r.id, r.reporter_profile_id, reporter.full_name AS reporter_name,
                   r.reported_profile_id, reported.full_name AS reported_name,
                   r.reason, r.description, r.status, r.created_at, r.reviewed_at, r.reviewed_by
            FROM reports r JOIN profiles reporter ON reporter.id = r.reporter_profile_id
            JOIN profiles reported ON reported.id = r.reported_profile_id
            """;

    private final JdbcClient jdbc;
    private final AdminAudit audit;

    AdminReportService(JdbcClient jdbc, AdminAudit audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    List<Report> queue(UUID adminId, Status status) {
        audit.requireAdmin(adminId);
        String order = status == Status.OPEN ? "r.created_at, r.id" : "r.reviewed_at DESC, r.id";
        return jdbc.sql(REPORTS + " WHERE r.status = :status ORDER BY " + order)
                .param("status", status.name()).query(Report.class).list();
    }

    Report detail(UUID adminId, UUID reportId) {
        audit.requireAdmin(adminId);
        return find(reportId);
    }

    @Transactional
    public Report review(UUID adminId, UUID reportId) {
        audit.requireAdmin(adminId);
        int changed = jdbc.sql("""
                UPDATE reports SET status = 'REVIEWED', reviewed_at = CURRENT_TIMESTAMP, reviewed_by = :admin
                WHERE id = :id AND status = 'OPEN'
                """).param("id", reportId).param("admin", adminId).update();
        if (changed == 1) {
            audit.record(adminId, "MEMBER_REPORT_REVIEWED", reportId, null);
        }
        return find(reportId);
    }

    private Report find(UUID reportId) {
        return jdbc.sql(REPORTS + " WHERE r.id = :id").param("id", reportId).query(Report.class)
                .optional().orElseThrow(() -> MemberSafetyService.failure(HttpStatus.NOT_FOUND,
                        "REPORT_NOT_FOUND", "This report is unavailable."));
    }

    enum Status { OPEN, REVIEWED }
    record Report(UUID id, UUID reporterProfileId, String reporterName, UUID reportedProfileId, String reportedName,
                  MemberSafetyService.Reason reason, String description, Status status, OffsetDateTime createdAt,
                  OffsetDateTime reviewedAt, UUID reviewedBy) {}
}
