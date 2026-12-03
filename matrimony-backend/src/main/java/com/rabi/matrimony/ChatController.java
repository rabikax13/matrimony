package com.rabi.matrimony;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
class ChatController {

    static final String PATH = "/api/chats";
    private static final String MESSAGES = PATH + "/{chatId}/messages";

    private final ChatService chats;

    ChatController(ChatService chats) {
        this.chats = chats;
    }

    @GetMapping(PATH)
    ResponseEntity<List<ChatService.Room>> rooms(Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(chats.rooms(UUID.fromString(authentication.getName())));
    }

    @GetMapping(MESSAGES)
    ResponseEntity<ChatService.History> history(Authentication authentication, @PathVariable UUID chatId,
                                                @RequestParam(required = false) UUID before) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(chats.history(UUID.fromString(authentication.getName()), chatId, before));
    }

    @PostMapping(MESSAGES)
    @ResponseStatus(HttpStatus.CREATED)
    ChatService.Message send(Authentication authentication, @PathVariable UUID chatId, @RequestBody ChatService.Draft draft) {
        return chats.send(UUID.fromString(authentication.getName()), chatId, draft).message();
    }
}
