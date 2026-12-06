package com.rabi.matrimony.service;

import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.dto.response.InterestView;
import com.rabi.matrimony.dto.response.InterestLink;
import com.rabi.matrimony.constants.InterestDecision;
import com.rabi.matrimony.constants.InterestDirection;
import com.rabi.matrimony.constants.InterestStatus;
import com.rabi.matrimony.dto.response.ApiError;
import com.rabi.matrimony.integration.InterestEmailAlert;
import com.rabi.matrimony.repository.NativeQueries;
import com.rabi.matrimony.repository.ProfileRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.rabi.matrimony.repository.NativeQueries.params;

@Service
public class InterestService {

    private final NativeQueries queries;
    private final ApprovedMemberProfiles profiles;
    private final ApplicationEventPublisher events;

    InterestService(NativeQueries queries, ApprovedMemberProfiles profiles, ApplicationEventPublisher events) {
        this.queries = queries;
        this.profiles = profiles;
        this.events = events;
    }

    @Transactional
    public InterestLink send(UUID receiver) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        UUID sender = profiles.requireViewer(accountId);
        if (sender.equals(receiver)) {
            throw failure(HttpStatus.BAD_REQUEST, "SELF_INTEREST", "You can’t send interest to your own profile.");
        }

        MemberSafetyService.lockPair(queries, sender, receiver);
        var created = queries.one(UUID.class, """
                INSERT INTO interests (id, sender_profile_id, receiver_profile_id)
                SELECT :id, :sender, p.id FROM profiles p JOIN accounts a ON a.id = p.account_id
                WHERE p.id = :receiver AND
                """ + ProfileRepository.APPROVED_ACTIVE_MEMBER + " AND " + MemberSafetyService.visiblePair(":sender", "p.id") + """
                  AND EXISTS (SELECT 1 FROM profiles p JOIN accounts a ON a.id = p.account_id
                              WHERE p.id = :sender AND
                """ + ProfileRepository.APPROVED_ACTIVE_MEMBER + """
                  )
                ON CONFLICT DO NOTHING RETURNING id
                """, params("id", UUID.randomUUID(), "sender", sender, "receiver", receiver));
        if (created.isPresent()) {
            UUID interestId = created.get();
            queries.one(String.class, """
                    SELECT priv.email_encrypted FROM account_private priv
                    JOIN profiles p ON p.account_id = priv.account_id
                    WHERE p.id = :receiver AND priv.email_encrypted IS NOT NULL
                    """, params("receiver", receiver))
                    .ifPresent(email -> events.publishEvent(new InterestEmailAlert.InterestCreated(interestId, email)));
            return new InterestLink(interestId, InterestStatus.PENDING, true);
        }
        if (between(sender, receiver) != null) {
            throw failure(HttpStatus.CONFLICT, "INTEREST_EXISTS", "An interest already exists between these profiles.");
        }
        throw ApprovedMemberProfiles.unavailable();
    }

    public InterestLink between(UUID viewer, UUID other) {
        return queries.one(InterestLinkRow.class, """
                SELECT id, status, sender_profile_id = :viewer AS outgoing FROM interests
                WHERE LEAST(sender_profile_id, receiver_profile_id) = LEAST(:viewer, :other)
                  AND GREATEST(sender_profile_id, receiver_profile_id) = GREATEST(:viewer, :other)
                  AND
                """ + MemberSafetyService.visiblePair(":viewer", ":other"), params("viewer", viewer, "other", other))
                .map(row -> new InterestLink(row.id(), InterestStatus.valueOf(row.status()), row.outgoing())).orElse(null);
    }

    public List<InterestView> list(InterestDirection direction) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        UUID viewer = profiles.requireViewer(accountId);
        return queries.rows(InterestViewRow.class, """
                SELECT i.id, p.id AS profile_id, p.full_name, p.city, i.status, i.created_at, i.responded_at
                FROM interests i JOIN profiles p ON p.id = i.%s JOIN accounts a ON a.id = p.account_id
                WHERE i.%s = :viewer AND %s AND %s
                ORDER BY i.created_at DESC, i.id DESC
                """.formatted(direction.other(), direction.owner(), ProfileRepository.APPROVED_ACTIVE_MEMBER,
                        MemberSafetyService.visiblePair(":viewer", "p.id")), params("viewer", viewer)).stream()
                .map(row -> new InterestView(row.id(), row.profileId(), row.fullName(), row.city(),
                        InterestStatus.valueOf(row.status()), row.createdAt(), row.respondedAt()))
                .toList();
    }

    @Transactional
    public InterestLink respond(UUID id, InterestDecision decision) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        UUID receiver = profiles.requireViewer(accountId);
        UUID sender = queries.one(UUID.class, "SELECT sender_profile_id FROM interests WHERE id = :id AND receiver_profile_id = :receiver", params("id", id, "receiver", receiver))
                .orElseThrow(InterestService::unavailable);
        MemberSafetyService.lockPair(queries, sender, receiver);
        String visible = MemberSafetyService.visiblePair(":receiver", "i.sender_profile_id");
        int changed = queries.update("""
                UPDATE interests i SET status = :status, responded_at = CURRENT_TIMESTAMP
                FROM profiles p JOIN accounts a ON a.id = p.account_id
                WHERE i.id = :id AND i.receiver_profile_id = :receiver AND i.status = 'PENDING'
                  AND p.id = i.sender_profile_id AND
                """ + ProfileRepository.APPROVED_ACTIVE_MEMBER + " AND " + visible, params("status", decision.name(), "id", id, "receiver", receiver));
        if (changed == 0) {
            boolean alreadyAnswered = queries.one(Boolean.class, """
                    SELECT EXISTS (SELECT 1 FROM interests i
                        WHERE id = :id AND receiver_profile_id = :receiver AND status <> 'PENDING' AND
                    """ + visible + ")", params("id", id, "receiver", receiver)).orElseThrow();
            if (alreadyAnswered) {
                throw failure(HttpStatus.CONFLICT, "INTEREST_ALREADY_ANSWERED", "This interest has already been answered.");
            }
            throw unavailable();
        }
        return new InterestLink(id, InterestStatus.valueOf(decision.name()), false);
    }

    private static ProfileService.ProfileFailure unavailable() {
        return failure(HttpStatus.NOT_FOUND, "INTEREST_NOT_FOUND", "This interest is unavailable.");
    }

    private static ProfileService.ProfileFailure failure(HttpStatus status, String code, String message) {
        return new ProfileService.ProfileFailure(status, new ApiError(code, message, Map.of()));
    }



    private record InterestLinkRow(UUID id, String status, boolean outgoing) {}

    private record InterestViewRow(UUID id, UUID profileId, String fullName, String city, String status,
                                   OffsetDateTime createdAt, OffsetDateTime respondedAt) {}


}
