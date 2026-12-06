package com.rabi.matrimony.config;

import com.rabi.matrimony.controller.ChatController;
import com.rabi.matrimony.websocket.ChatSocketHandler;
import com.rabi.matrimony.service.ChatService;

import com.rabi.matrimony.security.AccountSessionService;
import com.rabi.matrimony.security.JwtTokenService;
import com.rabi.matrimony.constants.AccountRole;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.security.core.Authentication;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.WebUtils;

import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

@Configuration
@EnableWebSocket
public class ChatSocketConfiguration implements WebSocketConfigurer {

    public static final String ACCESS = ChatSocketConfiguration.class.getName() + ".access";
    private static final Pattern CHAT_PATH = Pattern.compile("/api/chats/([0-9a-fA-F-]{36})/socket$");

    private final ChatSocketHandler handler;
    private final ChatService chats;
    private final AccountSessionService sessions;

    ChatSocketConfiguration(ChatSocketHandler handler, ChatService chats, AccountSessionService sessions) {
        this.handler = handler;
        this.chats = chats;
        this.sessions = sessions;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, ChatController.PATH + "/{chatId}/socket").addInterceptors(new HandshakeInterceptor() {
            @Override
            public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                           WebSocketHandler handler, Map<String, Object> attributes) {
                if (request.getHeaders().getOrigin() == null || !WebUtils.isSameOrigin(request)) {
                    response.setStatusCode(HttpStatus.FORBIDDEN);
                    return false;
                }
                if (!(request.getPrincipal() instanceof Authentication authentication)
                        || !authentication.isAuthenticated()
                        || !(authentication.getDetails() instanceof JwtTokenService.Token token)
                        || token.role() != AccountRole.MEMBER) {
                    response.setStatusCode(HttpStatus.UNAUTHORIZED);
                    return false;
                }
                var path = CHAT_PATH.matcher(request.getURI().getPath());
                if (!path.find()) {
                    response.setStatusCode(HttpStatus.NOT_FOUND);
                    return false;
                }
                try {
                    var access = new Access(token.accountId(), UUID.fromString(path.group(1)), token, sessions);
                    if (access.signedIn() && chats.canAccess(access.accountId(), access.chatId())) {
                        attributes.put(ACCESS, access);
                        return true;
                    }
                } catch (IllegalArgumentException ignored) {
                    // Invalid room IDs and account principals cannot open a socket.
                }
                response.setStatusCode(HttpStatus.FORBIDDEN);
                return false;
            }

            @Override
            public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                       WebSocketHandler handler, Exception exception) {
            }
        });
    }

    public record Access(UUID accountId, UUID chatId, JwtTokenService.Token token, AccountSessionService sessions) {
        public boolean signedIn() {
            return sessions.isCurrent(token);
        }
    }
}
