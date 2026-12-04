package com.rabi.matrimony;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
class MemberSafetyService {

    private final JdbcClient jdbc;
    private final ApprovedMemberProfiles profiles;
    private final ApplicationEventPublisher events;

    MemberSafetyService(JdbcClient jdbc, ApprovedMemberProfiles profiles, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.profiles = profiles;
        this.events = events;
    }

    @Transactional
    public void block(UUID accountId, UUID other) {
        UUID viewer = actor(accountId, other);
        lockPair(jdbc, viewer, other);
        requireTarget(other);

        int added = jdbc.sql("""
                INSERT INTO blocks (blocker_profile_id, blocked_profile_id)
                VALUES (:viewer, :other)
                ON CONFLICT DO NOTHING
                """).param("viewer", viewer).param("other", other).update();
        if (added == 1) {
            jdbc.sql("""
                    SELECT id FROM interests
                    WHERE LEAST(sender_profile_id, receiver_profile_id) = LEAST(:viewer, :other)
                      AND GREATEST(sender_profile_id, receiver_profile_id) = GREATEST(:viewer, :other)
                      AND status = 'ACCEPTED'
                    """).param("viewer", viewer).param("other", other).query(UUID.class).optional()
                    .ifPresent(chat -> {
                        jdbc.sql("DELETE FROM contact_sharing_consents WHERE interest_id = :interest")
                                .param("interest", chat).update();
                        events.publishEvent(new ChatBlocked(chat));
                    });
        }
    }

    @Transactional
    public void report(UUID accountId, UUID other, Reason reason, String description) {
        UUID viewer = actor(accountId, other);
        requireTarget(other);
        if (description != null && description.indexOf('\0') >= 0) {
            throw new ProfileService.ProfileFailure(HttpStatus.BAD_REQUEST,
                    new ApiError("VALIDATION_FAILED", "Check the submitted fields.",
                            Map.of("description", List.of("Enter text without null characters."))));
        }

        int added = jdbc.sql("""
                INSERT INTO reports (id, reporter_profile_id, reported_profile_id, reason, description)
                VALUES (:id, :viewer, :other, :reason, NULLIF(:description, ''))
                ON CONFLICT (reporter_profile_id, reported_profile_id) WHERE status = 'OPEN' DO NOTHING
                """).param("id", UUID.randomUUID()).param("viewer", viewer).param("other", other)
                .param("reason", reason.name()).param("description", description == null ? "" : description.strip())
                .update();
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
        boolean found = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM profiles p JOIN accounts a ON a.id = p.account_id
                               WHERE p.id = :other AND
                """ + ApprovedMemberProfiles.APPROVED_ACTIVE_MEMBER + ")")
                .param("other", other).query(Boolean.class).single();
        if (!found) throw ApprovedMemberProfiles.unavailable();
    }

    // Arguments are SQL expressions from callers. Values use JDBC parameters.
    static String visiblePair(String viewer, String other) {
        return """
                NOT EXISTS (SELECT 1 FROM blocks b
                    WHERE (b.blocker_profile_id = %1$s AND b.blocked_profile_id = %2$s)
                       OR (b.blocker_profile_id = %2$s AND b.blocked_profile_id = %1$s))
                """.formatted(viewer, other);
    }

    // Serialize a block with interest and chat writes in a consistent row order.
    static void lockPair(JdbcClient jdbc, UUID first, UUID second) {
        jdbc.sql("SELECT id FROM profiles WHERE id IN (:first, :second) ORDER BY id FOR NO KEY UPDATE")
                .param("first", first).param("second", second).query(UUID.class).list();
    }

    static ProfileService.ProfileFailure failure(HttpStatus status, String code, String message) {
        return new ProfileService.ProfileFailure(status, new ApiError(code, message, Map.of()));
    }

    enum Reason { HARASSMENT, SPAM, INAPPROPRIATE_CONTENT, FAKE_PROFILE, OTHER }

    record ChatBlocked(UUID chatId) {}
}
