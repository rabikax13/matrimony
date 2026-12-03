package com.rabi.matrimony;

import jakarta.servlet.http.HttpSession;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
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
class ChatSocketConfiguration implements WebSocketConfigurer {

    static final String ACCESS = ChatSocketConfiguration.class.getName() + ".access";
    private static final Pattern CHAT_PATH = Pattern.compile("/api/chats/([0-9a-fA-F-]{36})/socket$");

    private final ChatSocketHandler handler;
    private final ChatService chats;

    ChatSocketConfiguration(ChatSocketHandler handler, ChatService chats) {
        this.handler = handler;
        this.chats = chats;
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
                if (!(request instanceof ServletServerHttpRequest servlet)
                        || !(request.getPrincipal() instanceof Authentication authentication)
                        || !member(authentication)) {
                    response.setStatusCode(HttpStatus.UNAUTHORIZED);
                    return false;
                }
                var path = CHAT_PATH.matcher(request.getURI().getPath());
                if (!path.find()) {
                    response.setStatusCode(HttpStatus.NOT_FOUND);
                    return false;
                }
                try {
                    var access = new Access(UUID.fromString(authentication.getName()), UUID.fromString(path.group(1)),
                            servlet.getServletRequest().getSession(false));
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

    private static boolean member(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated()
                && authentication.getAuthorities().stream().anyMatch(role -> "ROLE_MEMBER".equals(role.getAuthority()));
    }

    record Access(UUID accountId, UUID chatId, HttpSession session) {
        boolean signedIn() {
            if (session == null) {
                return false;
            }
            try {
                var context = session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
                return context instanceof SecurityContext security && member(security.getAuthentication())
                        && accountId.toString().equals(security.getAuthentication().getName());
            } catch (IllegalStateException expiredOrSignedOut) {
                return false;
            }
        }
    }
}
