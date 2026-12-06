package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.constants.PhotoVariant;
import com.rabi.matrimony.dto.request.ModerationRequest;

import com.rabi.matrimony.constants.ReviewDecision;

import com.rabi.matrimony.dto.response.ProfileReview;

import com.rabi.matrimony.dto.response.PhotoReview;

import com.rabi.matrimony.dto.response.ApiError;

import org.springframework.http.HttpStatus;
import com.rabi.matrimony.repository.NativeQueries;

import static com.rabi.matrimony.repository.NativeQueries.params;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AdminModeration {

    private static final String DUPLICATE_PHOTO = """
            EXISTS (SELECT 1 FROM photos other JOIN profiles f ON other.profile_id = f.id
                    JOIN accounts a ON f.account_id = a.id
                    WHERE other.content_sha256 = p.content_sha256 AND other.profile_id <> p.profile_id
                      AND a.status = 'ACTIVE')
            """;

    private final NativeQueries queries;
    private final AdminAudit audit;
    private final PhotoDelivery delivery;
    private final AutomaticProfileModeration automaticModeration;

    AdminModeration(NativeQueries queries, AdminAudit audit, PhotoDelivery delivery,
                    AutomaticProfileModeration automaticModeration) {
        this.queries = queries;
        this.audit = audit;
        this.delivery = delivery;
        this.automaticModeration = automaticModeration;
    }

    @Transactional
    public void submit() {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        int saved = queries.update("""
                UPDATE profiles f SET approval_status = 'PENDING'
                WHERE f.account_id = :account AND f.approval_status IN ('DRAFT', 'REJECTED', 'PENDING')
                  AND (f.approval_status = 'PENDING' OR EXISTS (SELECT 1 FROM photos
                      WHERE profile_id = f.id AND approval_status IN ('PENDING', 'APPROVED')))
                """,
                params("account", accountId));
        if (saved == 0) {
            throw conflict("Complete your profile and upload a photo before submitting it for review.");
        }
    }

    public List<PhotoReview> photos() {
        UUID admin = SecurityUtil.getCurrentAccountId();
        audit.requireAdmin(admin);
        return queries.rows(PhotoRow.class, """
                SELECT p.id, f.id AS profile_id, f.full_name, %s AS duplicate_photo
                FROM photos p JOIN profiles f ON p.profile_id = f.id
                WHERE p.approval_status = 'PENDING'
                ORDER BY p.uploaded_at, p.id LIMIT 100
                """.formatted(DUPLICATE_PHOTO),
                params()).stream()
                .map(photo -> new PhotoReview(photo.id(), photo.profileId(), photo.fullName(),
                        delivery.link(admin, photo.id(), PhotoVariant.WATERMARKED), photo.duplicatePhoto())).toList();
    }

    public List<ProfileReview> profiles() {
        UUID admin = SecurityUtil.getCurrentAccountId();
        audit.requireAdmin(admin);
        return queries.rows(ProfileReview.class, """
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
                """,
                params());
    }

    @Transactional
    public void decidePhoto(UUID photo, ModerationRequest request) {
        UUID admin = SecurityUtil.getCurrentAccountId();
        audit.requireAdmin(admin);
        if (request.status() == ReviewDecision.APPROVED && !Boolean.TRUE.equals(request.photoChecksConfirmed())) {
            throw new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST,
                    new ApiError("PHOTO_CHECKS_REQUIRED", "Confirm the photo checks before approving.", Map.of()));
        }
        String reason = reasonFor(request);
        UUID profileId = queries.one(UUID.class, """
                SELECT f.id FROM profiles f JOIN photos p ON p.profile_id = f.id
                WHERE p.id = :id AND p.approval_status = 'PENDING'
                FOR UPDATE OF f
                """,
                params("id", photo))
                .orElseThrow(() -> conflict("This photo is no longer awaiting review."));
        if (request.status() == ReviewDecision.APPROVED && reason == null && queries.one(Boolean.class,
                "SELECT " + DUPLICATE_PHOTO + " FROM photos p WHERE p.id = :id",
                params("id", photo)).orElseThrow()) {
            throw duplicateReasonRequired();
        }
        int changed = queries.update("""
                UPDATE photos SET approval_status = :status
                WHERE id = :id AND approval_status = 'PENDING'
                """,
                params("status", request.status().name(), "id", photo));
        if (changed == 0) throw conflict("This photo is no longer awaiting review.");
        audit.record(admin, "PHOTO_" + request.status(), photo, reason);
        automaticModeration.evaluate(profileId);
    }

    @Transactional
    public void decideProfile(UUID profile, ModerationRequest request) {
        UUID admin = SecurityUtil.getCurrentAccountId();
        audit.requireAdmin(admin);
        String reason = reasonFor(request);
        boolean flagged = queries.one(Boolean.class, """
                SELECT COALESCE(moderation_reason IN ('DUPLICATE_PROFILE', 'DUPLICATE_PHOTO'), false)
                FROM profiles WHERE id = :id FOR UPDATE
                """,
                params("id", profile)).orElse(false);
        if (request.status() == ReviewDecision.APPROVED && reason == null && flagged) throw duplicateReasonRequired();
        int changed = queries.update("""
                UPDATE profiles f SET approval_status = :status, automatically_approved = false, moderation_reason = NULL
                WHERE id = :id AND approval_status = 'PENDING'
                  AND (:rejected OR (f.review_confirmed
                      AND EXISTS (SELECT 1 FROM partner_preferences p WHERE p.profile_id = f.id)
                      AND EXISTS (SELECT 1 FROM photos p WHERE p.profile_id = f.id AND p.approval_status = 'APPROVED')))
                """,
                params("status", request.status().name(), "rejected", request.status() == ReviewDecision.REJECTED, "id", profile));
        if (changed == 0) throw conflict("Approval requires a pending profile with saved preferences and an approved photo.");
        audit.record(admin, "PROFILE_" + request.status(), profile, reason);
    }

    private ProfileService.ProfileFailure duplicateReasonRequired() {
        return new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST,
                new ApiError("DUPLICATE_REVIEW_REASON_REQUIRED", "Explain why this match can be approved.", Map.of()));
    }

    private String reasonFor(ModerationRequest request) {
        String reason = request.reason() == null ? "" : request.reason().strip();
        if (request.status() == ReviewDecision.REJECTED && reason.isEmpty()) {
            throw new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST, new ApiError("VALIDATION_FAILED",
                    "Check the submitted fields.", Map.of("reason", List.of("Enter a reason for rejection."))));
        }
        return reason.isEmpty() ? null : reason;
    }

    private ProfileService.ProfileFailure conflict(String message) {
        return new ProfileService.ProfileFailure(HttpStatus.CONFLICT,
                new ApiError("REVIEW_UNAVAILABLE", message, Map.of()));
    }

    record PhotoRow(UUID id, UUID profileId, String fullName, boolean duplicatePhoto) {}


}
