package com.rabi.matrimony.websocket;

import com.rabi.matrimony.dto.request.CallSignalRequest;
import com.rabi.matrimony.constants.CallAction;
import com.rabi.matrimony.dto.response.ChatMessage;
import com.rabi.matrimony.dto.request.ChatMessageRequest;
import com.rabi.matrimony.config.ChatSocketConfiguration;
import com.rabi.matrimony.security.AccountSessionService;
import org.springframework.scheduling.annotation.Scheduled;
import com.rabi.matrimony.service.AccountErasureService;
import com.rabi.matrimony.service.BillingService;
import com.rabi.matrimony.service.CallSignaling;
import com.rabi.matrimony.service.ChatService;
import com.rabi.matrimony.service.MemberSafetyService;
import com.rabi.matrimony.service.ProfileService;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
public class ChatSocketHandler extends TextWebSocketHandler {

    private final ConcurrentMap<UUID, ConcurrentMap<String, Connection>> rooms = new ConcurrentHashMap<>();
    private final ChatService chats;
    private final JsonMapper json;
    private final CallSignaling calls;

    ChatSocketHandler(ChatService chats, JsonMapper json, CallSignaling calls) {
        this.chats = chats;
        this.json = json;
        this.calls = calls;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        var access = access(session);
        if (access == null || !access.signedIn()) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        session.setTextMessageSizeLimit(32 * 1024);
        var connection = new Connection(access, new ConcurrentWebSocketSessionDecorator(session, 5_000, 64 * 1024));
        rooms.compute(access.chatId(), (id, listeners) -> {
            var active = listeners == null ? new ConcurrentHashMap<String, Connection>() : listeners;
            active.put(session.getId(), connection);
            return active;
        });
        if (!allowed(connection)) {
            close(connection, CloseStatus.POLICY_VIOLATION);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage text) throws IOException {
        var access = access(session);
        var listeners = access == null ? null : rooms.get(access.chatId());
        var connection = listeners == null ? null : listeners.get(session.getId());
        if (connection == null || !allowed(connection)) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }

        boolean signaling = false;
        try {
            var frame = json.readTree(text.getPayload());
            signaling = "call".equals(frame.path("type").asString());
            if (signaling) {
                var signal = json.treeToValue(frame, CallSignalRequest.class);
                var peers = signal.action() == CallAction.INVITE
                        ? listeners.values().stream().map(this::callPeer).toList()
                        : java.util.List.<CallSignaling.Peer>of();
                calls.receive(access.chatId(), callPeer(connection), signal, peers);
                return;
            }
            var draft = json.treeToValue(frame, ChatMessageRequest.class);
            var stored = chats.send(access.accountId(), access.chatId(), draft);
            if (!stored.inserted() && allowed(connection)) {
                deliver(connection, new MessageEvent("message", stored.message()));
            }
        } catch (JacksonException invalidJson) {
            if (signaling) {
                close(connection, CloseStatus.POLICY_VIOLATION);
            } else {
                deliver(connection, new ErrorEvent("error", "CHAT_MESSAGE_INVALID", "Send a valid chat message."));
            }
        } catch (ProfileService.ProfileFailure failure) {
            if ("CHAT_UNAVAILABLE".equals(failure.error.code())) {
                session.close(CloseStatus.POLICY_VIOLATION);
                return;
            }
            deliver(connection, new ErrorEvent("error", failure.error.code(), failure.error.message()));
        }
    }

    @TransactionalEventListener
    void broadcast(ChatService.Posted event) {
        var listeners = rooms.get(event.chatId());
        if (listeners == null) {
            return;
        }
        var message = new MessageEvent("message", event.message());
        for (var connection : listeners.values()) {
            if (allowed(connection)) {
                deliver(connection, message);
            } else {
                close(connection, CloseStatus.POLICY_VIOLATION);
            }
        }
    }

    @TransactionalEventListener
    void closeBlockedChat(MemberSafetyService.ChatBlocked event) {
        closeRoom(event.chatId());
    }

    @TransactionalEventListener
    void closeErasedChats(AccountErasureService.ChatsErased event) {
        event.chatIds().forEach(this::closeRoom);
    }

    @TransactionalEventListener
    public void revokePlus(BillingService.PlusRevoked event) {
        for (var entry : rooms.entrySet()) {
            if (entry.getValue().values().stream().anyMatch(connection -> connection.access().accountId().equals(event.accountId()))) {
                closeRoom(entry.getKey());
            }
        }
    }

    @TransactionalEventListener
    void closeSignedOutSockets(AccountSessionService.Revoked event) {
        for (var listeners : rooms.values()) {
            for (var connection : listeners.values()) {
                if (connection.access().token().id().equals(event.tokenId())) {
                    close(connection, CloseStatus.POLICY_VIOLATION);
                }
            }
        }
    }

    @Scheduled(fixedDelay = 15_000)
    void closeExpiredSockets() {
        for (var listeners : rooms.values()) {
            for (var connection : listeners.values()) {
                if (!connection.access().signedIn()) {
                    close(connection, CloseStatus.POLICY_VIOLATION);
                }
            }
        }
    }

    private void closeRoom(UUID chatId) {
        calls.closeChat(chatId);
        var listeners = rooms.remove(chatId);
        if (listeners != null) {
            listeners.values().forEach(connection -> close(connection, CloseStatus.POLICY_VIOLATION));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        var access = access(session);
        if (access != null) {
            calls.disconnected(access.chatId(), session.getId());
            rooms.computeIfPresent(access.chatId(), (id, listeners) -> {
                listeners.remove(session.getId());
                return listeners.isEmpty() ? null : listeners;
            });
        }
    }

    private CallSignaling.Peer callPeer(Connection connection) {
        return new CallSignaling.Peer(connection.socket().getId(), connection.access().accountId(),
                () -> allowed(connection), event -> deliver(connection, event));
    }

    private boolean allowed(Connection connection) {
        var access = connection.access();
        return access.signedIn() && chats.canAccess(access.accountId(), access.chatId());
    }

    private void deliver(Connection connection, Object event) {
        try {
            connection.socket().sendMessage(new TextMessage(json.writeValueAsString(event)));
        } catch (IOException | IllegalStateException disconnected) {
            close(connection, CloseStatus.SERVER_ERROR);
        }
    }

    private void close(Connection connection, CloseStatus status) {
        try {
            connection.socket().close(status);
        } catch (IOException ignored) {
            afterConnectionClosed(connection.socket(), status);
        }
    }

    private ChatSocketConfiguration.Access access(WebSocketSession session) {
        return (ChatSocketConfiguration.Access) session.getAttributes().get(ChatSocketConfiguration.ACCESS);
    }

    private record Connection(ChatSocketConfiguration.Access access, WebSocketSession socket) {}
    private record MessageEvent(String type, ChatMessage message) {}
    private record ErrorEvent(String type, String code, String message) {}
}
