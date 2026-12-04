package com.rabi.matrimony;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
class AutomaticProfileModeration {

    private final JdbcClient jdbc;
    private final AdminAudit audit;

    AutomaticProfileModeration(JdbcClient jdbc, AdminAudit audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void evaluate(UUID profileId) {
        var profile = jdbc.sql("""
                SELECT f.approval_status, f.automatically_approved,
                       a.status = 'ACTIVE' AND a.role = 'MEMBER' AND f.review_confirmed
                       AND EXISTS (SELECT 1 FROM partner_preferences p WHERE p.profile_id = f.id) AS ready,
                       EXISTS (SELECT 1 FROM photos p WHERE p.profile_id = f.id
                               AND p.variants_ready AND p.approval_status IN ('PENDING', 'APPROVED')) AS has_photo
                FROM profiles f JOIN accounts a ON a.id = f.account_id
                WHERE f.id = :id
                FOR UPDATE OF f
                """).param("id", profileId).query(ProfileState.class).single();
        if (profile.automaticallyApproved() && profile.approvalStatus().equals("APPROVED") && !profile.hasPhoto()) {
            jdbc.sql("""
                    UPDATE profiles SET approval_status = 'PENDING', automatically_approved = false,
                                        moderation_reason = 'PHOTO_REQUIRED', review_confirmed = false
                    WHERE id = :id
                    """).param("id", profileId).update();
            audit.record(null, "PROFILE_AUTO_UNPUBLISHED", profileId, "No eligible profile photo");
            return;
        }
        if (!profile.approvalStatus().equals("PENDING") || !profile.ready()) return;

        Reason reason = reviewReason(profileId, profile.hasPhoto());
        jdbc.sql("""
                UPDATE profiles SET approval_status = :status, automatically_approved = :automatic,
                                    moderation_reason = :reason
                WHERE id = :id
                """).param("id", profileId).param("status", reason == null ? "APPROVED" : "PENDING")
                .param("automatic", reason == null).param("reason", reason == null ? null : reason.name()).update();
        if (reason == null) audit.record(null, "PROFILE_AUTO_APPROVED", profileId, null);
    }

    private Reason reviewReason(UUID profileId, boolean hasPhoto) {
        if (!hasPhoto) return Reason.PHOTO_REQUIRED;

        boolean duplicateIdentity = jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM profiles f
                    JOIN profiles other
                      ON other.normalized_full_name = f.normalized_full_name
                     AND other.date_of_birth = f.date_of_birth AND other.id <> f.id
                    JOIN accounts a ON a.id = other.account_id
                    WHERE f.id = :id AND other.approval_status IN ('PENDING', 'APPROVED') AND a.status = 'ACTIVE'
                )
                """).param("id", profileId).query(Boolean.class).single();
        if (duplicateIdentity) return Reason.DUPLICATE_PROFILE;

        boolean duplicatePhoto = jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM photos p
                    JOIN photos other ON other.content_sha256 = p.content_sha256 AND other.profile_id <> p.profile_id
                    JOIN profiles f ON f.id = other.profile_id
                    JOIN accounts a ON a.id = f.account_id
                    WHERE p.profile_id = :id AND p.approval_status IN ('PENDING', 'APPROVED') AND a.status = 'ACTIVE'
                )
                """).param("id", profileId).query(Boolean.class).single();
        return duplicatePhoto ? Reason.DUPLICATE_PHOTO : null;
    }

    private enum Reason { PHOTO_REQUIRED, DUPLICATE_PROFILE, DUPLICATE_PHOTO }

    private record ProfileState(String approvalStatus, boolean automaticallyApproved, boolean ready, boolean hasPhoto) {}
}
