package com.rabi.matrimony.controller;

import com.rabi.matrimony.dto.response.CallConfiguration;
import com.rabi.matrimony.dto.response.ChatHistory;
import com.rabi.matrimony.dto.response.ChatRoom;
import com.rabi.matrimony.dto.response.ChatMessage;
import com.rabi.matrimony.dto.request.ChatMessageRequest;

import com.rabi.matrimony.service.ChatService;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
public class ChatController {

    public static final String PATH = "/api/chats";
    private static final String MESSAGES = PATH + "/{chatId}/messages";

    private final ChatService chats;

    ChatController(ChatService chats) {
        this.chats = chats;
    }

    @GetMapping(PATH)
    ResponseEntity<List<ChatRoom>> rooms() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(chats.rooms());
    }

    @GetMapping(MESSAGES)
    ResponseEntity<ChatHistory> history(@PathVariable UUID chatId,
                                                @RequestParam(required = false) UUID before) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(chats.history(chatId, before));
    }

    @GetMapping(PATH + "/{chatId}/call-config")
    ResponseEntity<CallConfiguration> callConfig(@PathVariable UUID chatId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(chats.callConfig(chatId));
    }

    @PostMapping(MESSAGES)
    @ResponseStatus(HttpStatus.CREATED)
    ChatMessage send(@PathVariable UUID chatId, @RequestBody ChatMessageRequest draft) {
        return chats.send(chatId, draft);
    }
}
