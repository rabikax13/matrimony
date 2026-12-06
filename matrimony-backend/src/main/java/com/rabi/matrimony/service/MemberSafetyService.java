package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.constants.MemberReportReason;
import com.rabi.matrimony.dto.response.ApiError;
import com.rabi.matrimony.repository.NativeQueries;
import com.rabi.matrimony.repository.ProfileRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.rabi.matrimony.repository.NativeQueries.params;

@Service
public class MemberSafetyService {

    private final NativeQueries queries;
    private final ApprovedMemberProfiles profiles;
    private final ApplicationEventPublisher events;

    MemberSafetyService(NativeQueries queries, ApprovedMemberProfiles profiles, ApplicationEventPublisher events) {
        this.queries = queries;
        this.profiles = profiles;
        this.events = events;
    }

    @Transactional
    public void block(UUID other) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        UUID viewer = actor(accountId, other);
        lockPair(queries, viewer, other);
        requireTarget(other);

        int added = queries.update("""
                INSERT INTO blocks (blocker_profile_id, blocked_profile_id)
                VALUES (:viewer, :other)
                ON CONFLICT DO NOTHING
                """, params("viewer", viewer, "other", other));
        if (added == 1) {
            queries.one(UUID.class, """
                    SELECT id FROM interests
                    WHERE LEAST(sender_profile_id, receiver_profile_id) = LEAST(:viewer, :other)
                      AND GREATEST(sender_profile_id, receiver_profile_id) = GREATEST(:viewer, :other)
                      AND status = 'ACCEPTED'
                    """, params("viewer", viewer, "other", other))
                    .ifPresent(chat -> {
                        queries.update("DELETE FROM contact_sharing_consents WHERE interest_id = :interest", params("interest", chat));
                        events.publishEvent(new ChatBlocked(chat));
                    });
        }
    }

    @Transactional
    public void report(UUID other, MemberReportReason reason, String description) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        UUID viewer = actor(accountId, other);
        requireTarget(other);
        if (description != null && description.indexOf('\0') >= 0) {
            throw new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST,
                    new ApiError("VALIDATION_FAILED", "Check the submitted fields.",
                            Map.of("description", List.of("Enter text without null characters."))));
        }

        int added = queries.update("""
                INSERT INTO reports (id, reporter_profile_id, reported_profile_id, reason, description)
                VALUES (:id, :viewer, :other, :reason, NULLIF(:description, ''))
                ON CONFLICT (reporter_profile_id, reported_profile_id) WHERE status = 'OPEN' DO NOTHING
                """, params("id", UUID.randomUUID(),
                        "viewer", viewer, "other", other, "reason", reason.name(),
                        "description", description == null ? "" : description.strip()));
        if (added == 0) {
            throw failure(HttpStatus.CONFLICT, "REPORT_ALREADY_OPEN", "You already have an open report for this profile.");
        }
    }

    private UUID actor(UUID accountId, UUID other) {
        UUID viewer = profiles.requireViewer(accountId);
        if (viewer.equals(other)) {
            throw failure(HttpStatus.BAD_REQUEST, "SAFETY_SELF_ACTION", "Choose a profile other than your own.");
        }
        return viewer;
    }

    private void requireTarget(UUID other) {
        boolean found = queries.one(Boolean.class, """
                SELECT EXISTS (SELECT 1 FROM profiles p JOIN accounts a ON a.id = p.account_id
                               WHERE p.id = :other AND
                """ + ProfileRepository.APPROVED_ACTIVE_MEMBER + ")", params("other", other)).orElseThrow();
        if (!found) throw ApprovedMemberProfiles.unavailable();
    }

    // Arguments are SQL expressions from callers. Values use bound parameters.
    public static String visiblePair(String viewer, String other) {
        return """
                NOT EXISTS (SELECT 1 FROM blocks b
                    WHERE (b.blocker_profile_id = %1$s AND b.blocked_profile_id = %2$s)
                       OR (b.blocker_profile_id = %2$s AND b.blocked_profile_id = %1$s))
                """.formatted(viewer, other);
    }

    // Serialize a block with interest and chat writes in a consistent row order.
    public static void lockPair(NativeQueries queries, UUID first, UUID second) {
        queries.rows(UUID.class, "SELECT id FROM profiles WHERE id IN (:first, :second) ORDER BY id FOR NO KEY UPDATE", params("first", first, "second", second));
    }

    public static ProfileService.ProfileFailure failure(HttpStatus status, String code, String message) {
        return new ProfileService.ProfileFailure(status, new ApiError(code, message, Map.of()));
    }


    public record ChatBlocked(UUID chatId) {}
}
