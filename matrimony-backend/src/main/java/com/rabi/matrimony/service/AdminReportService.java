package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import jakarta.persistence.Tuple;

import com.rabi.matrimony.exception.NotFound;

import com.rabi.matrimony.dto.response.MemberReport;

import com.rabi.matrimony.constants.ReportStatus;

import com.rabi.matrimony.constants.MemberReportReason;

import com.rabi.matrimony.repository.NativeQueries;

import static com.rabi.matrimony.repository.NativeQueries.params;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class AdminReportService {

    private static final String REPORTS = """
            SELECT r.id, r.reporter_profile_id, reporter.full_name AS reporter_name,
                   r.reported_profile_id, reported.full_name AS reported_name,
                   r.reason, r.description, r.status, r.created_at, r.reviewed_at, r.reviewed_by
            FROM reports r JOIN profiles reporter ON reporter.id = r.reporter_profile_id
            JOIN profiles reported ON reported.id = r.reported_profile_id
            """;

    private final NativeQueries queries;
    private final AdminAudit audit;

    AdminReportService(NativeQueries queries, AdminAudit audit) {
        this.queries = queries;
        this.audit = audit;
    }

    public List<MemberReport> queue(ReportStatus status) {
        UUID adminId = SecurityUtil.getCurrentAccountId();
        audit.requireAdmin(adminId);
        String order = status == ReportStatus.OPEN ? "r.created_at, r.id" : "r.reviewed_at DESC, r.id";
        return queries.rows(Tuple.class, REPORTS + " WHERE r.status = :status ORDER BY " + order,
                params("status", status.name())).stream().map(this::report).toList();
    }

    public MemberReport detail(UUID reportId) {
        UUID adminId = SecurityUtil.getCurrentAccountId();
        audit.requireAdmin(adminId);
        return find(reportId);
    }

    @Transactional
    public MemberReport review(UUID reportId) {
        UUID adminId = SecurityUtil.getCurrentAccountId();
        audit.requireAdmin(adminId);
        int changed = queries.update("""
                UPDATE reports SET status = 'REVIEWED', reviewed_at = CURRENT_TIMESTAMP, reviewed_by = :admin
                WHERE id = :id AND status = 'OPEN'
                """,
                params("id", reportId, "admin", adminId));
        if (changed == 1) {
            audit.record(adminId, "MEMBER_REPORT_REVIEWED", reportId, null);
        }
        return find(reportId);
    }

    private MemberReport find(UUID reportId) {
        return queries.one(Tuple.class, REPORTS + " WHERE r.id = :id",
                params("id", reportId)).map(this::report).orElseThrow(() ->
                        new NotFound("REPORT_NOT_FOUND", "This report is unavailable."));
    }

    private MemberReport report(Tuple row) {
        return new MemberReport(row.get("id", UUID.class), row.get("reporter_profile_id", UUID.class),
                row.get("reporter_name", String.class), row.get("reported_profile_id", UUID.class),
                row.get("reported_name", String.class), MemberReportReason.valueOf(row.get("reason", String.class)),
                row.get("description", String.class), ReportStatus.valueOf(row.get("status", String.class)),
                NativeQueries.timestamp(row, "created_at"), NativeQueries.timestamp(row, "reviewed_at"),
                row.get("reviewed_by", UUID.class));
    }
}
