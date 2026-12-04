package com.rabi.matrimony;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
class InterestService {

    private final JdbcClient jdbc;
    private final ApprovedMemberProfiles profiles;
    private final ApplicationEventPublisher events;

    InterestService(JdbcClient jdbc, ApprovedMemberProfiles profiles, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.profiles = profiles;
        this.events = events;
    }

    @Transactional
    public InterestLink send(UUID accountId, UUID receiver) {
        UUID sender = profiles.requireViewer(accountId);
        if (sender.equals(receiver)) {
            throw failure(HttpStatus.BAD_REQUEST, "SELF_INTEREST", "You can’t send interest to your own profile.");
        }

        MemberSafetyService.lockPair(jdbc, sender, receiver);
        var created = jdbc.sql("""
                INSERT INTO interests (id, sender_profile_id, receiver_profile_id)
                SELECT :id, :sender, p.id FROM profiles p JOIN accounts a ON a.id = p.account_id
                WHERE p.id = :receiver AND
                """ + ApprovedMemberProfiles.APPROVED_ACTIVE_MEMBER + " AND " + MemberSafetyService.visiblePair(":sender", "p.id") + """
                  AND EXISTS (SELECT 1 FROM profiles p JOIN accounts a ON a.id = p.account_id
                              WHERE p.id = :sender AND
                """ + ApprovedMemberProfiles.APPROVED_ACTIVE_MEMBER + """
                  )
                ON CONFLICT DO NOTHING RETURNING id
                """).param("id", UUID.randomUUID()).param("sender", sender).param("receiver", receiver)
                .query(UUID.class).optional();
        if (created.isPresent()) {
            UUID interestId = created.get();
            jdbc.sql("""
                    SELECT priv.email_encrypted FROM account_private priv
                    JOIN profiles p ON p.account_id = priv.account_id
                    WHERE p.id = :receiver AND priv.email_encrypted IS NOT NULL
                    """).param("receiver", receiver).query(String.class).optional()
                    .ifPresent(email -> events.publishEvent(new InterestEmailAlert.InterestCreated(interestId, email)));
            return new InterestLink(interestId, Status.PENDING, true);
        }
        if (between(sender, receiver) != null) {
            throw failure(HttpStatus.CONFLICT, "INTEREST_EXISTS", "An interest already exists between these profiles.");
        }
        throw ApprovedMemberProfiles.unavailable();
    }

    InterestLink between(UUID viewer, UUID other) {
        return jdbc.sql("""
                SELECT id, status, sender_profile_id = :viewer AS outgoing FROM interests
                WHERE LEAST(sender_profile_id, receiver_profile_id) = LEAST(:viewer, :other)
                  AND GREATEST(sender_profile_id, receiver_profile_id) = GREATEST(:viewer, :other)
                  AND
                """ + MemberSafetyService.visiblePair(":viewer", ":other")).param("viewer", viewer).param("other", other).query(InterestLink.class).optional().orElse(null);
    }

    List<InterestView> list(UUID accountId, Direction direction) {
        UUID viewer = profiles.requireViewer(accountId);
        return jdbc.sql("""
                SELECT i.id, p.id AS profile_id, p.full_name, p.city, i.status, i.created_at, i.responded_at
                FROM interests i JOIN profiles p ON p.id = i.%s JOIN accounts a ON a.id = p.account_id
                WHERE i.%s = :viewer AND %s AND %s
                ORDER BY i.created_at DESC, i.id DESC
                """.formatted(direction.other, direction.owner, ApprovedMemberProfiles.APPROVED_ACTIVE_MEMBER,
                        MemberSafetyService.visiblePair(":viewer", "p.id")))
                .param("viewer", viewer).query(InterestView.class).list();
    }

    @Transactional
    public InterestLink respond(UUID accountId, UUID id, Decision decision) {
        UUID receiver = profiles.requireViewer(accountId);
        UUID sender = jdbc.sql("SELECT sender_profile_id FROM interests WHERE id = :id AND receiver_profile_id = :receiver")
                .param("id", id).param("receiver", receiver).query(UUID.class).optional()
                .orElseThrow(InterestService::unavailable);
        MemberSafetyService.lockPair(jdbc, sender, receiver);
        String visible = MemberSafetyService.visiblePair(":receiver", "i.sender_profile_id");
        int changed = jdbc.sql("""
                UPDATE interests i SET status = :status, responded_at = CURRENT_TIMESTAMP
                FROM profiles p JOIN accounts a ON a.id = p.account_id
                WHERE i.id = :id AND i.receiver_profile_id = :receiver AND i.status = 'PENDING'
                  AND p.id = i.sender_profile_id AND
                """ + ApprovedMemberProfiles.APPROVED_ACTIVE_MEMBER + " AND " + visible)
                .param("status", decision.name()).param("id", id).param("receiver", receiver).update();
        if (changed == 0) {
            boolean alreadyAnswered = jdbc.sql("""
                    SELECT EXISTS (SELECT 1 FROM interests i
                        WHERE id = :id AND receiver_profile_id = :receiver AND status <> 'PENDING' AND
                    """ + visible + ")").param("id", id).param("receiver", receiver).query(Boolean.class).single();
            if (alreadyAnswered) {
                throw failure(HttpStatus.CONFLICT, "INTEREST_ALREADY_ANSWERED", "This interest has already been answered.");
            }
            throw unavailable();
        }
        return new InterestLink(id, Status.valueOf(decision.name()), false);
    }

    private static ProfileService.ProfileFailure unavailable() {
        return failure(HttpStatus.NOT_FOUND, "INTEREST_NOT_FOUND", "This interest is unavailable.");
    }

    private static ProfileService.ProfileFailure failure(HttpStatus status, String code, String message) {
        return new ProfileService.ProfileFailure(status, new ApiError(code, message, Map.of()));
    }

    enum Status { PENDING, ACCEPTED, DECLINED }
    enum Decision { ACCEPTED, DECLINED }

    enum Direction {
        SENT("sender_profile_id", "receiver_profile_id"),
        RECEIVED("receiver_profile_id", "sender_profile_id");

        private final String owner;
        private final String other;

        Direction(String owner, String other) {
            this.owner = owner;
            this.other = other;
        }
    }

    record InterestLink(UUID id, Status status, boolean outgoing) {}

    record InterestView(UUID id, UUID profileId, String fullName, String city, Status status,
                        OffsetDateTime createdAt, OffsetDateTime respondedAt) {}
}
