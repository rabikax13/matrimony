package com.rabi.matrimony;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
class ChatService {

    private static final int PAGE_SIZE = 50;
    private static final int MAX_MESSAGE_LENGTH = 1000;
    private static final String ACTIVE_PAIR = """
            FROM interests i
            JOIN profiles mine ON mine.id IN (i.sender_profile_id, i.receiver_profile_id)
            JOIN accounts my_account ON my_account.id = mine.account_id
            JOIN profiles other ON other.id = CASE WHEN mine.id = i.sender_profile_id
                THEN i.receiver_profile_id ELSE i.sender_profile_id END
            JOIN accounts other_account ON other_account.id = other.account_id
            WHERE i.status = 'ACCEPTED' AND mine.account_id = :accountId
              AND mine.approval_status = 'APPROVED' AND other.approval_status = 'APPROVED'
              AND my_account.status = 'ACTIVE' AND other_account.status = 'ACTIVE'
              AND my_account.role = 'MEMBER' AND other_account.role = 'MEMBER' AND
            """ + MemberSafetyService.visiblePair("mine.id", "other.id");
    private static final String OWN_PLUS = BillingService.activePlus("my_account.id");
    private static final String OTHER_PLUS = BillingService.activePlus("other_account.id");
    private static final String ROOM_COLUMNS = """
            SELECT i.id, mine.id AS my_profile_id, other.id AS other_profile_id, other.full_name AS other_name,
            """ + OWN_PLUS + " AS your_plus, (" + OWN_PLUS + " AND " + OTHER_PLUS + ") AS chat_available ";
    private static final String MESSAGE_COLUMNS = "id, sender_profile_id, message_text AS text, created_at";

    private final JdbcClient jdbc;
    private final ApprovedMemberProfiles profiles;
    private final ContactNumberFilter contactFilter;
    private final ApplicationEventPublisher events;
    private final BillingService billing;

    ChatService(JdbcClient jdbc, ApprovedMemberProfiles profiles, ContactNumberFilter contactFilter,
                ApplicationEventPublisher events, BillingService billing) {
        this.jdbc = jdbc;
        this.profiles = profiles;
        this.contactFilter = contactFilter;
        this.events = events;
        this.billing = billing;
    }

    List<Room> rooms(UUID accountId) {
        profiles.requireViewer(accountId);
        return jdbc.sql(ROOM_COLUMNS + ACTIVE_PAIR
                        + " ORDER BY i.responded_at DESC, i.id DESC")
                .param("accountId", accountId).param("plusProvider", billing.provider()).query(Room.class).list();
    }

    boolean canAccess(UUID accountId, UUID chatId) {
        return room(accountId, chatId).filter(Room::chatAvailable).isPresent();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public History history(UUID accountId, UUID chatId, UUID before) {
        var room = requireRoom(accountId, chatId);
        String sql = "SELECT " + MESSAGE_COLUMNS + " FROM chat_messages WHERE interest_id = :chatId";
        if (before != null) {
            sql += """
                     AND (created_at, id) < (SELECT created_at, id FROM chat_messages
                                             WHERE id = :before AND interest_id = :chatId)
                    """;
        }
        var query = jdbc.sql(sql + " ORDER BY created_at DESC, id DESC LIMIT :limit")
                .param("chatId", chatId).param("limit", PAGE_SIZE + 1);
        if (before != null) {
            query.param("before", before);
        }
        var rows = query.query(Message.class).list();
        UUID nextBefore = rows.size() > PAGE_SIZE ? rows.get(PAGE_SIZE - 1).id() : null;
        return new History(room, rows.stream().limit(PAGE_SIZE).toList().reversed(), nextBefore);
    }

    @Transactional
    public StoredMessage send(UUID accountId, UUID chatId, Draft draft) {
        var room = requireRoom(accountId, chatId);
        String text = draft == null || draft.text() == null ? "" : draft.text().strip();
        if (draft == null || draft.id() == null || text.isBlank() || text.length() > MAX_MESSAGE_LENGTH
                || text.indexOf('\0') >= 0) {
            throw error(HttpStatus.BAD_REQUEST, "CHAT_MESSAGE_INVALID", "Enter a message of 1 to 1,000 characters.");
        }
        if (contactFilter.containsContact(text)) {
            throw error(HttpStatus.BAD_REQUEST, "CHAT_CONTACT_BLOCKED",
                    "Remove phone numbers, email addresses, links, or social handles before sending.");
        }

        MemberSafetyService.lockPair(jdbc, room.myProfileId(), room.otherProfileId());
        var inserted = jdbc.sql("""
                INSERT INTO chat_messages (id, interest_id, sender_profile_id, message_text)
                SELECT :messageId, i.id, mine.id, :text
                """ + ACTIVE_PAIR + """
                  AND i.id = :chatId AND
                """ + OWN_PLUS + " AND " + OTHER_PLUS + " " + """
                ON CONFLICT (id) DO NOTHING
                RETURNING
                """ + MESSAGE_COLUMNS)
                .param("messageId", draft.id()).param("accountId", accountId).param("chatId", chatId)
                .param("plusProvider", billing.provider()).param("text", text).query(Message.class).optional();
        if (inserted.isPresent()) {
            var message = inserted.get();
            events.publishEvent(new Posted(chatId, message));
            return new StoredMessage(message, true);
        }
        requireRoom(accountId, chatId);
        var existing = jdbc.sql("SELECT " + MESSAGE_COLUMNS + """
                 FROM chat_messages WHERE id = :id AND interest_id = :chatId AND sender_profile_id = :sender
                """).param("id", draft.id()).param("chatId", chatId).param("sender", room.myProfileId())
                .query(Message.class).optional().filter(message -> message.text().equals(text))
                .orElseThrow(() -> error(HttpStatus.CONFLICT, "CHAT_MESSAGE_CONFLICT", "This message could not be sent. Try typing it again."));
        return new StoredMessage(existing, false);
    }

    Room requireRoom(UUID accountId, UUID chatId) {
        var room = room(accountId, chatId).orElseThrow(ChatService::unavailable);
        if (!room.yourPlus()) {
            throw error(HttpStatus.FORBIDDEN, "PLUS_REQUIRED", "Matrimony Plus unlocks messages and calls.");
        }
        if (!room.chatAvailable()) {
            throw error(HttpStatus.FORBIDDEN, "PAIR_PLUS_REQUIRED", "Both members need active Plus for messages and calls.");
        }
        return room;
    }

    private Optional<Room> room(UUID accountId, UUID chatId) {
        return jdbc.sql(ROOM_COLUMNS + ACTIVE_PAIR
                        + " AND i.id = :chatId")
                .param("accountId", accountId).param("chatId", chatId).param("plusProvider", billing.provider()).query(Room.class).optional();
    }

    private static ProfileService.ProfileFailure unavailable() {
        return error(HttpStatus.NOT_FOUND, "CHAT_UNAVAILABLE", "This chat is unavailable.");
    }

    private static ProfileService.ProfileFailure error(HttpStatus status, String code, String message) {
        return new ProfileService.ProfileFailure(status, new ApiError(code, message, Map.of()));
    }

    record Draft(UUID id, String text) {}
    record Message(UUID id, UUID senderProfileId, String text, OffsetDateTime createdAt) {}
    record Room(UUID id, UUID myProfileId, UUID otherProfileId, String otherName, boolean yourPlus, boolean chatAvailable) {}
    record History(Room room, List<Message> messages, UUID nextBefore) {}
    record StoredMessage(Message message, boolean inserted) {}
    record Posted(UUID chatId, Message message) {}
}
