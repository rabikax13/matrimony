package com.rabi.matrimony;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
class AdminModeration {

    private static final String DUPLICATE_PHOTO = """
            EXISTS (SELECT 1 FROM photos other JOIN profiles f ON other.profile_id = f.id
                    JOIN accounts a ON f.account_id = a.id
                    WHERE other.content_sha256 = p.content_sha256 AND other.profile_id <> p.profile_id
                      AND a.status = 'ACTIVE')
            """;

    private final JdbcClient jdbc;
    private final AdminAudit audit;
    private final PhotoDelivery delivery;
    private final AutomaticProfileModeration automaticModeration;

    AdminModeration(JdbcClient jdbc, AdminAudit audit, PhotoDelivery delivery,
                    AutomaticProfileModeration automaticModeration) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.delivery = delivery;
        this.automaticModeration = automaticModeration;
    }

    void submit(UUID accountId) {
        int saved = jdbc.sql("""
                UPDATE profiles f SET approval_status = 'PENDING'
                WHERE f.account_id = :account AND f.approval_status IN ('DRAFT', 'REJECTED', 'PENDING')
                  AND (f.approval_status = 'PENDING' OR EXISTS (SELECT 1 FROM photos
                      WHERE profile_id = f.id AND approval_status IN ('PENDING', 'APPROVED')))
                """).param("account", accountId).update();
        if (saved == 0) {
            throw conflict("Complete your profile and upload a photo before submitting it for review.");
        }
    }

    List<PhotoReview> photos(UUID admin) {
        audit.requireAdmin(admin);
        return jdbc.sql("""
                SELECT p.id, f.id AS profile_id, f.full_name, %s AS duplicate_photo
                FROM photos p JOIN profiles f ON p.profile_id = f.id
                WHERE p.approval_status = 'PENDING'
                ORDER BY p.uploaded_at, p.id LIMIT 100
                """.formatted(DUPLICATE_PHOTO)).query(PhotoRow.class).list().stream()
                .map(photo -> new PhotoReview(photo.id(), photo.profileId(), photo.fullName(),
                        delivery.link(admin, photo.id(), PhotoVariants.Variant.WATERMARKED), photo.duplicatePhoto())).toList();
    }

    List<ProfileReview> profiles(UUID admin) {
        audit.requireAdmin(admin);
        return jdbc.sql("""
                SELECT f.id, f.full_name, f.gender, f.date_of_birth, f.marital_status, f.height_cm,
                       f.city, f.education, f.occupation, f.annual_income, f.about_me, f.moderation_reason,
                       EXISTS (SELECT 1 FROM photos p WHERE p.profile_id = f.id
                           AND p.approval_status = 'APPROVED') AS has_approved_photo,
                       f.review_confirmed AND EXISTS (SELECT 1 FROM partner_preferences p
                           WHERE p.profile_id = f.id) AS preferences_ready
                FROM profiles f WHERE f.approval_status = 'PENDING'
                    AND f.review_confirmed
                    AND EXISTS (SELECT 1 FROM partner_preferences p WHERE p.profile_id = f.id)
                    AND f.moderation_reason IS DISTINCT FROM 'PHOTO_REQUIRED'
                ORDER BY f.updated_at, f.id LIMIT 100
                """).query(ProfileReview.class).list();
    }

    @Transactional
    public void decidePhoto(UUID admin, UUID photo, Decision request) {
        audit.requireAdmin(admin);
        if (request.status() == Status.APPROVED && !Boolean.TRUE.equals(request.photoChecksConfirmed())) {
            throw new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST,
                    new ApiError("PHOTO_CHECKS_REQUIRED", "Confirm the photo checks before approving.", Map.of()));
        }
        String reason = reasonFor(request);
        UUID profileId = jdbc.sql("""
                SELECT f.id FROM profiles f JOIN photos p ON p.profile_id = f.id
                WHERE p.id = :id AND p.approval_status = 'PENDING'
                FOR UPDATE OF f
                """).param("id", photo).query(UUID.class).optional()
                .orElseThrow(() -> conflict("This photo is no longer awaiting review."));
        if (request.status() == Status.APPROVED && reason == null && jdbc.sql(
                "SELECT " + DUPLICATE_PHOTO + " FROM photos p WHERE p.id = :id")
                .param("id", photo).query(Boolean.class).single()) {
            throw duplicateReasonRequired();
        }
        int changed = jdbc.sql("""
                UPDATE photos SET approval_status = :status
                WHERE id = :id AND approval_status = 'PENDING'
                """).param("status", request.status().name()).param("id", photo).update();
        if (changed == 0) throw conflict("This photo is no longer awaiting review.");
        audit.record(admin, "PHOTO_" + request.status(), photo, reason);
        automaticModeration.evaluate(profileId);
    }

    @Transactional
    public void decideProfile(UUID admin, UUID profile, Decision request) {
        audit.requireAdmin(admin);
        String reason = reasonFor(request);
        boolean flagged = jdbc.sql("""
                SELECT COALESCE(moderation_reason IN ('DUPLICATE_PROFILE', 'DUPLICATE_PHOTO'), false)
                FROM profiles WHERE id = :id FOR UPDATE
                """).param("id", profile).query(Boolean.class).optional().orElse(false);
        if (request.status() == Status.APPROVED && reason == null && flagged) throw duplicateReasonRequired();
        int changed = jdbc.sql("""
                UPDATE profiles f SET approval_status = :status, automatically_approved = false, moderation_reason = NULL
                WHERE id = :id AND approval_status = 'PENDING'
                  AND (:rejected OR (f.review_confirmed
                      AND EXISTS (SELECT 1 FROM partner_preferences p WHERE p.profile_id = f.id)
                      AND EXISTS (SELECT 1 FROM photos p WHERE p.profile_id = f.id AND p.approval_status = 'APPROVED')))
                """).param("status", request.status().name()).param("rejected", request.status() == Status.REJECTED)
                .param("id", profile).update();
        if (changed == 0) throw conflict("Approval requires a pending profile with saved preferences and an approved photo.");
        audit.record(admin, "PROFILE_" + request.status(), profile, reason);
    }

    private ProfileService.ProfileFailure duplicateReasonRequired() {
        return new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST,
                new ApiError("DUPLICATE_REVIEW_REASON_REQUIRED", "Explain why this match can be approved.", Map.of()));
    }

    private String reasonFor(Decision request) {
        String reason = request.reason() == null ? "" : request.reason().strip();
        if (request.status() == Status.REJECTED && reason.isEmpty()) {
            throw new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST, new ApiError("VALIDATION_FAILED",
                    "Check the submitted fields.", Map.of("reason", List.of("Enter a reason for rejection."))));
        }
        return reason.isEmpty() ? null : reason;
    }

    private ProfileService.ProfileFailure conflict(String message) {
        return new ProfileService.ProfileFailure(HttpStatus.CONFLICT,
                new ApiError("REVIEW_UNAVAILABLE", message, Map.of()));
    }

    enum Status { APPROVED, REJECTED }

    record Decision(@NotNull Status status, @Size(max = 500) String reason, Boolean photoChecksConfirmed) {}
    record PhotoRow(UUID id, UUID profileId, String fullName, boolean duplicatePhoto) {}
    record PhotoReview(UUID id, UUID profileId, String fullName, String previewUrl, boolean duplicatePhoto) {}
    record ProfileReview(UUID id, String fullName, String gender, LocalDate dateOfBirth, String maritalStatus,
                         int heightCm, String city, String education, String occupation, java.math.BigDecimal annualIncome,
                         String aboutMe, String moderationReason, boolean hasApprovedPhoto, boolean preferencesReady) {}
}
