package com.rabi.matrimony.service;

import com.rabi.matrimony.dto.response.CallSignalResponse;
import com.rabi.matrimony.dto.request.CallSignalRequest;
import com.rabi.matrimony.constants.CallMedia;
import com.rabi.matrimony.constants.CallAction;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.rabi.matrimony.constants.CallAction.*;
import static org.junit.jupiter.api.Assertions.*;

class CallSignalingTest {
    private final CallSignaling calls = new CallSignaling();
    private final UUID chat = UUID.randomUUID();
    private final UUID call = UUID.randomUUID();

    @Test
    void relaysMediaSetupOnlyAfterAcceptAndOnlyBetweenSelectedTabs() {
        var caller = new Tab(UUID.randomUUID());
        var otherCallerTab = new Tab(caller.account);
        var recipient = new Tab(UUID.randomUUID());
        var otherRecipientTab = new Tab(recipient.account);
        var listeners = List.of(caller.peer, otherCallerTab.peer, recipient.peer, otherRecipientTab.peer);

        calls.receive(chat, caller.peer, frame(INVITE, null), listeners);
        assertEquals(INVITE, recipient.events.getLast().action());
        assertEquals(INVITE, otherRecipientTab.events.getLast().action());
        assertTrue(otherCallerTab.events.isEmpty());
        calls.receive(chat, caller.peer, frame(OFFER, "v=0"), listeners);
        calls.receive(chat, otherCallerTab.peer, frame(ACCEPT, null), listeners);
        assertTrue(caller.events.isEmpty());
        assertEquals(1, recipient.events.size());

        calls.receive(chat, recipient.peer, frame(ACCEPT, null), listeners);
        assertEquals(ACCEPT, caller.events.getLast().action());
        assertEquals(END, otherRecipientTab.events.getLast().action());
        calls.receive(chat, otherRecipientTab.peer, frame(ANSWER, "v=0"), listeners);
        assertEquals(1, caller.events.size());
        calls.receive(chat, caller.peer, frame(OFFER, "v=0"), listeners);
        assertEquals(OFFER, recipient.events.getLast().action());
        calls.receive(chat, recipient.peer, frame(ANSWER, "v=0"), listeners);
        assertEquals(ANSWER, caller.events.getLast().action());

        recipient.allowed.set(false);
        calls.expireCalls();
        assertEquals(END, caller.events.getLast().action());
        assertEquals(END, recipient.events.getLast().action());
        int frameCount = recipient.events.size();
        calls.receive(chat, caller.peer, frame(OFFER, "v=0"), listeners);
        assertEquals(frameCount, recipient.events.size());
    }

    @Test
    void disconnectingASelectedTabEndsTheCallForBothMembers() {
        var caller = new Tab(UUID.randomUUID());
        var recipient = new Tab(UUID.randomUUID());
        var listeners = List.of(caller.peer, recipient.peer);
        calls.receive(chat, caller.peer, frame(INVITE, null), listeners);
        calls.receive(chat, recipient.peer, frame(ACCEPT, null), listeners);
        calls.disconnected(chat, recipient.peer.id());
        assertEquals(END, caller.events.getLast().action());
        assertEquals(END, recipient.events.getLast().action());
    }

    private CallSignalRequest frame(CallAction action, String sdp) {
        return new CallSignalRequest("call", action, call, CallMedia.VIDEO, sdp, null);
    }

    private static class Tab {
        final UUID account;
        final AtomicBoolean allowed = new AtomicBoolean(true);
        final List<CallSignalResponse> events = new ArrayList<>();
        final CallSignaling.Peer peer;

        Tab(UUID account) {
            this.account = account;
            this.peer = new CallSignaling.Peer(UUID.randomUUID().toString(), account,
                    allowed::get, event -> events.add((CallSignalResponse) event));
        }
    }
}
