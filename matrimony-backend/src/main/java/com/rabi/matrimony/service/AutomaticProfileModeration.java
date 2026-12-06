package com.rabi.matrimony.service;

import com.rabi.matrimony.constants.ModerationReason;
import com.rabi.matrimony.repository.NativeQueries;

import static com.rabi.matrimony.repository.NativeQueries.params;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class AutomaticProfileModeration {

    private final NativeQueries queries;
    private final AdminAudit audit;

    AutomaticProfileModeration(NativeQueries queries, AdminAudit audit) {
        this.queries = queries;
        this.audit = audit;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void evaluate(UUID profileId) {
        var profile = queries.one(ProfileState.class, """
                SELECT f.approval_status, f.automatically_approved,
                       a.status = 'ACTIVE' AND a.role = 'MEMBER' AND f.review_confirmed
                       AND EXISTS (SELECT 1 FROM partner_preferences p WHERE p.profile_id = f.id) AS ready,
                       EXISTS (SELECT 1 FROM photos p WHERE p.profile_id = f.id
                               AND p.variants_ready AND p.approval_status IN ('PENDING', 'APPROVED')) AS has_photo
                FROM profiles f JOIN accounts a ON a.id = f.account_id
                WHERE f.id = :id
                FOR UPDATE OF f
                """,
                params("id", profileId)).orElseThrow();
        if (profile.automaticallyApproved() && profile.approvalStatus().equals("APPROVED") && !profile.hasPhoto()) {
            queries.update("""
                    UPDATE profiles SET approval_status = 'PENDING', automatically_approved = false,
                                        moderation_reason = 'PHOTO_REQUIRED', review_confirmed = false
                    WHERE id = :id
                    """,
                    params("id", profileId));
            audit.record(null, "PROFILE_AUTO_UNPUBLISHED", profileId, "No eligible profile photo");
            return;
        }
        if (!profile.approvalStatus().equals("PENDING") || !profile.ready()) return;

        ModerationReason reason = reviewReason(profileId, profile.hasPhoto());
        queries.update("""
                UPDATE profiles SET approval_status = :status, automatically_approved = :automatic,
                                    moderation_reason = :reason
                WHERE id = :id
                """,
                params("id", profileId, "status", reason == null ? "APPROVED" : "PENDING", "automatic", reason == null, "reason", reason == null ? null : reason.name()));
        if (reason == null) audit.record(null, "PROFILE_AUTO_APPROVED", profileId, null);
    }

    private ModerationReason reviewReason(UUID profileId, boolean hasPhoto) {
        if (!hasPhoto) return ModerationReason.PHOTO_REQUIRED;

        boolean duplicateIdentity = queries.one(Boolean.class, """
                SELECT EXISTS (
                    SELECT 1 FROM profiles f
                    JOIN profiles other
                      ON other.normalized_full_name = f.normalized_full_name
                     AND other.date_of_birth = f.date_of_birth AND other.id <> f.id
                    JOIN accounts a ON a.id = other.account_id
                    WHERE f.id = :id AND other.approval_status IN ('PENDING', 'APPROVED') AND a.status = 'ACTIVE'
                )
                """,
                params("id", profileId)).orElseThrow();
        if (duplicateIdentity) return ModerationReason.DUPLICATE_PROFILE;

        boolean duplicatePhoto = queries.one(Boolean.class, """
                SELECT EXISTS (
                    SELECT 1 FROM photos p
                    JOIN photos other ON other.content_sha256 = p.content_sha256 AND other.profile_id <> p.profile_id
                    JOIN profiles f ON f.id = other.profile_id
                    JOIN accounts a ON a.id = f.account_id
                    WHERE p.profile_id = :id AND p.approval_status IN ('PENDING', 'APPROVED') AND a.status = 'ACTIVE'
                )
                """,
                params("id", profileId)).orElseThrow();
        return duplicatePhoto ? ModerationReason.DUPLICATE_PHOTO : null;
    }


    private record ProfileState(String approvalStatus, boolean automaticallyApproved, boolean ready, boolean hasPhoto) {}
}
