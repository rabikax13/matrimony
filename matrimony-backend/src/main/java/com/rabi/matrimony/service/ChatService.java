package com.rabi.matrimony.service;

import com.rabi.matrimony.dto.response.CallConfiguration;
import com.rabi.matrimony.config.CallMediaConfiguration;
import com.rabi.matrimony.utils.SecurityUtil;
import com.rabi.matrimony.dto.response.ChatHistory;
import com.rabi.matrimony.dto.response.ChatRoom;
import com.rabi.matrimony.dto.response.ChatMessage;
import com.rabi.matrimony.dto.request.ChatMessageRequest;
import com.rabi.matrimony.dto.response.ApiError;
import com.rabi.matrimony.security.ContactNumberFilter;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import com.rabi.matrimony.repository.NativeQueries;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.rabi.matrimony.repository.NativeQueries.params;

@Service
public class ChatService {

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

    private final NativeQueries queries;
    private final ApprovedMemberProfiles profiles;
    private final ContactNumberFilter contactFilter;
    private final ApplicationEventPublisher events;
    private final BillingService billing;
    private final CallMediaConfiguration callMedia;

    ChatService(NativeQueries queries, ApprovedMemberProfiles profiles, ContactNumberFilter contactFilter,
                ApplicationEventPublisher events, BillingService billing, CallMediaConfiguration callMedia) {
        this.queries = queries;
        this.profiles = profiles;
        this.contactFilter = contactFilter;
        this.events = events;
        this.billing = billing;
        this.callMedia = callMedia;
    }

    public List<ChatRoom> rooms() {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        profiles.requireViewer(accountId);
        return queries.rows(ChatRoom.class, ROOM_COLUMNS + ACTIVE_PAIR
                        + " ORDER BY i.responded_at DESC, i.id DESC", params("accountId", accountId, "plusProvider", billing.provider()));
    }

    public boolean canAccess(UUID accountId, UUID chatId) {
        return room(accountId, chatId).filter(ChatRoom::chatAvailable).isPresent();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ChatHistory history(UUID chatId, UUID before) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        var room = requireRoom(accountId, chatId);
        String sql = "SELECT " + MESSAGE_COLUMNS + " FROM chat_messages WHERE interest_id = :chatId";
        if (before != null) {
            sql += """
                     AND (created_at, id) < (SELECT created_at, id FROM chat_messages
                                             WHERE id = :before AND interest_id = :chatId)
                    """;
        }
        var parameters = params("chatId", chatId, "limit", PAGE_SIZE + 1);
        if (before != null) parameters.put("before", before);
        var rows = queries.rows(ChatMessage.class, sql + " ORDER BY created_at DESC, id DESC LIMIT :limit", parameters);
        UUID nextBefore = rows.size() > PAGE_SIZE ? rows.get(PAGE_SIZE - 1).id() : null;
        return new ChatHistory(room, rows.stream().limit(PAGE_SIZE).toList().reversed(), nextBefore);
    }

    public CallConfiguration callConfig(UUID chatId) {
        UUID accountId = SecurityUtil.getCurrentAccountId();
        requireRoom(accountId, chatId);
        return callMedia.forAccount(accountId);
    }

    @Transactional
    public ChatMessage send(UUID chatId, ChatMessageRequest request) {
        return send(SecurityUtil.getCurrentAccountId(), chatId, request).message();
    }

    @Transactional
    public StoredMessage send(UUID accountId, UUID chatId, ChatMessageRequest draft) {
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

        MemberSafetyService.lockPair(queries, room.myProfileId(), room.otherProfileId());
        var inserted = queries.one(ChatMessage.class, """
                INSERT INTO chat_messages (id, interest_id, sender_profile_id, message_text)
                SELECT :messageId, i.id, mine.id, :text
                """ + ACTIVE_PAIR + """
                  AND i.id = :chatId AND
                """ + OWN_PLUS + " AND " + OTHER_PLUS + " " + """
                ON CONFLICT (id) DO NOTHING
                RETURNING
                """ + MESSAGE_COLUMNS, params("messageId", draft.id(),
                        "accountId", accountId, "chatId", chatId, "plusProvider", billing.provider(),
                        "text", text));
        if (inserted.isPresent()) {
            var message = inserted.get();
            events.publishEvent(new Posted(chatId, message));
            return new StoredMessage(message, true);
        }
        requireRoom(accountId, chatId);
        var existing = queries.one(ChatMessage.class, "SELECT " + MESSAGE_COLUMNS + """
                 FROM chat_messages WHERE id = :id AND interest_id = :chatId AND sender_profile_id = :sender
                """, params("id", draft.id(), "chatId", chatId, "sender", room.myProfileId())).filter(message -> message.text().equals(text))
                .orElseThrow(() -> error(HttpStatus.CONFLICT, "CHAT_MESSAGE_CONFLICT", "This message could not be sent. Try typing it again."));
        return new StoredMessage(existing, false);
    }

    public ChatRoom requireRoom(UUID accountId, UUID chatId) {
        var room = room(accountId, chatId).orElseThrow(ChatService::unavailable);
        if (!room.yourPlus()) {
            throw error(HttpStatus.FORBIDDEN, "PLUS_REQUIRED", "Matrimony Plus unlocks messages and calls.");
        }
        if (!room.chatAvailable()) {
            throw error(HttpStatus.FORBIDDEN, "PAIR_PLUS_REQUIRED", "Both members need active Plus for messages and calls.");
        }
        return room;
    }

    private Optional<ChatRoom> room(UUID accountId, UUID chatId) {
        return queries.one(ChatRoom.class, ROOM_COLUMNS + ACTIVE_PAIR
                        + " AND i.id = :chatId", params("accountId", accountId, "chatId", chatId, "plusProvider", billing.provider()));
    }

    private static ProfileService.ProfileFailure unavailable() {
        return error(HttpStatus.NOT_FOUND, "CHAT_UNAVAILABLE", "This chat is unavailable.");
    }

    private static ProfileService.ProfileFailure error(HttpStatus status, String code, String message) {
        return new ProfileService.ProfileFailure(status, new ApiError(code, message, Map.of()));
    }

    public record StoredMessage(ChatMessage message, boolean inserted) {}
    public record Posted(UUID chatId, ChatMessage message) {}
}
