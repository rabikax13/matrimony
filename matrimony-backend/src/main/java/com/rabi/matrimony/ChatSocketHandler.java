package com.rabi.matrimony;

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
class ChatSocketHandler extends TextWebSocketHandler {

    private final ConcurrentMap<UUID, ConcurrentMap<String, Connection>> rooms = new ConcurrentHashMap<>();
    private final ChatService chats;
    private final JsonMapper json;

    ChatSocketHandler(ChatService chats, JsonMapper json) {
        this.chats = chats;
        this.json = json;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        var access = access(session);
        if (access == null || !access.signedIn()) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        session.setTextMessageSizeLimit(16 * 1024);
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

        try {
            var draft = json.readValue(text.getPayload(), ChatService.Draft.class);
            var stored = chats.send(access.accountId(), access.chatId(), draft);
            if (!stored.inserted() && allowed(connection)) {
                deliver(connection, new MessageEvent("message", stored.message()));
            }
        } catch (JacksonException invalidJson) {
            deliver(connection, new ErrorEvent("error", "CHAT_MESSAGE_INVALID", "Send a valid chat message."));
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

    private void closeRoom(UUID chatId) {
        var listeners = rooms.remove(chatId);
        if (listeners != null) {
            listeners.values().forEach(connection -> close(connection, CloseStatus.POLICY_VIOLATION));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        var access = access(session);
        if (access != null) {
            rooms.computeIfPresent(access.chatId(), (id, listeners) -> {
                listeners.remove(session.getId());
                return listeners.isEmpty() ? null : listeners;
            });
        }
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
    private record MessageEvent(String type, ChatService.Message message) {}
    private record ErrorEvent(String type, String code, String message) {}
}
