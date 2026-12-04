package com.rabi.matrimony;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.IntStream;

@Component
class CallSignaling {
    private static final Duration RING_TIME = Duration.ofSeconds(40);
    private static final Duration CALL_TIME = Duration.ofHours(1);
    private static final int MAX_ICE_PER_PEER = 96;
    private final Map<UUID, Call> calls = new ConcurrentHashMap<>();
    private final List<Object> roomLocks = IntStream.range(0, 64).mapToObj(index -> new Object()).toList();

    void receive(UUID chat, Peer sender, Signal signal, List<Peer> listeners) {
        synchronized (roomLock(chat)) {
            if (signal.callId() == null || signal.action() == null || !sender.allowed().getAsBoolean()) return;
            if (signal.action() == Action.INVITE) {
                invite(chat, sender, signal, listeners);
                return;
            }

            Call call = calls.get(chat);
            if (call == null || !call.id.equals(signal.callId()) || !call.includes(sender)) return;
            if (expiredOrUnavailable(call)) {
                finish(chat, call, "This call is no longer available.");
                return;
            }

            switch (signal.action()) {
                case ACCEPT -> {
                    if (call.callee == null && !call.isCaller(sender)) accept(call, sender);
                }
                case DECLINE -> {
                    if (call.callee == null && !call.isCaller(sender)) finish(chat, call, "Call declined.");
                }
                case END -> {
                    if (call.callee != null || call.isCaller(sender)) finish(chat, call, "Call ended.");
                }
                case OFFER, ANSWER, ICE -> relay(call, sender, signal);
                case INVITE -> throw new IllegalStateException("Invite already handled");
            }
        }
    }

    private void invite(UUID chat, Peer sender, Signal signal, List<Peer> listeners) {
        if (signal.media() == null) return;
        Call current = calls.get(chat);
        if (current != null) {
            if (!current.id.equals(signal.callId()) || !current.isCaller(sender)) {
                sender.send().accept(Event.end(signal.callId(), "A call is already in progress in this chat."));
            }
            return;
        }
        var recipients = listeners.stream().filter(peer -> !peer.accountId().equals(sender.accountId()))
                .filter(peer -> peer.allowed().getAsBoolean()).toList();
        if (recipients.isEmpty()) {
            sender.send().accept(Event.end(signal.callId(), "The other member needs to open this chat to receive your call."));
            return;
        }
        var call = new Call(signal.callId(), signal.media(), sender, recipients);
        calls.put(chat, call);
        var ring = new Event("call", Action.INVITE, call.id, call.media, null, null, null);
        recipients.forEach(peer -> peer.send().accept(ring));
    }

    private void accept(Call call, Peer sender) {
        var otherTabs = call.recipients.stream().filter(peer -> !peer.id().equals(sender.id())).toList();
        call.callee = sender;
        call.recipients = List.of(sender);
        call.deadline = Instant.now().plus(CALL_TIME);
        var accepted = new Event("call", Action.ACCEPT, call.id, call.media, null, null, null);
        call.caller.send().accept(accepted);
        sender.send().accept(accepted);
        otherTabs.forEach(peer -> peer.send().accept(Event.end(call.id, "Call answered in another tab.")));
    }

    private void relay(Call call, Peer sender, Signal signal) {
        if (call.callee == null) return;
        boolean caller = call.isCaller(sender);
        switch (signal.action()) {
            case OFFER -> {
                if (!caller || call.offered || !validSdp(signal.sdp())) return;
                call.offered = true;
            }
            case ANSWER -> {
                if (caller || !call.offered || call.answered || !validSdp(signal.sdp())) return;
                call.answered = true;
            }
            case ICE -> {
                if (!validIce(signal.candidate())) return;
                if (caller && ++call.callerIce > MAX_ICE_PER_PEER) return;
                if (!caller && ++call.calleeIce > MAX_ICE_PER_PEER) return;
            }
            default -> { return; }
        }
        Peer target = caller ? call.callee : call.caller;
        target.send().accept(new Event("call", signal.action(), call.id, call.media,
                signal.action() == Action.ICE ? null : signal.sdp(),
                signal.action() == Action.ICE ? signal.candidate() : null, null));
    }

    void disconnected(UUID chat, String socketId) {
        synchronized (roomLock(chat)) {
            Call call = calls.get(chat);
            if (call == null) return;
            if (call.caller.id().equals(socketId) || call.callee != null && call.callee.id().equals(socketId)) {
                finish(chat, call, "The other member left the call.");
            } else if (call.callee == null) {
                call.recipients = call.recipients.stream().filter(peer -> !peer.id().equals(socketId)).toList();
                if (call.recipients.isEmpty()) finish(chat, call, "The other member left the chat.");
            }
        }
    }

    void closeChat(UUID chat) {
        synchronized (roomLock(chat)) {
            Call call = calls.get(chat);
            if (call != null) finish(chat, call, "This call is no longer available.");
        }
    }

    @Scheduled(fixedDelay = 3000)
    void expireCalls() {
        for (UUID chat : calls.keySet()) {
            synchronized (roomLock(chat)) {
                Call call = calls.get(chat);
                if (call != null && expiredOrUnavailable(call)) {
                    finish(chat, call, call.callee == null ? "The call wasn’t answered." : "This call is no longer available.");
                }
            }
        }
    }

    private boolean expiredOrUnavailable(Call call) {
        return !Instant.now().isBefore(call.deadline) || !call.caller.allowed().getAsBoolean()
                || call.recipients.stream().noneMatch(peer -> peer.allowed().getAsBoolean());
    }

    private void finish(UUID chat, Call call, String reason) {
        calls.remove(chat, call);
        var end = Event.end(call.id, reason);
        call.caller.send().accept(end);
        call.recipients.forEach(peer -> peer.send().accept(end));
    }

    private Object roomLock(UUID room) {
        return roomLocks.get(Math.floorMod(room.hashCode(), roomLocks.size()));
    }

    private static boolean validSdp(String sdp) {
        return sdp != null && sdp.startsWith("v=0") && sdp.length() <= 24_000;
    }

    private static boolean validIce(Ice ice) {
        return ice != null && ice.candidate() != null && ice.candidate().startsWith("candidate:")
                && ice.candidate().length() <= 2_048 && (ice.sdpMid() != null || ice.sdpMLineIndex() != null)
                && (ice.sdpMid() == null || ice.sdpMid().length() <= 64)
                && (ice.sdpMLineIndex() == null || ice.sdpMLineIndex() >= 0 && ice.sdpMLineIndex() < 16)
                && (ice.usernameFragment() == null || ice.usernameFragment().length() <= 256);
    }

    enum Action { INVITE, ACCEPT, DECLINE, END, OFFER, ANSWER, ICE }
    enum Media { VOICE, VIDEO }
    record Ice(String candidate, String sdpMid, Integer sdpMLineIndex, String usernameFragment) {}
    record Signal(String type, Action action, UUID callId, Media media, String sdp, Ice candidate) {}
    record Peer(String id, UUID accountId, BooleanSupplier allowed, Consumer<Object> send) {}
    record Event(String type, Action action, UUID callId, Media media, String sdp, Ice candidate, String message) {
        static Event end(UUID id, String message) {
            return new Event("call", Action.END, id, null, null, null, message);
        }
    }

    private static final class Call {
        final UUID id;
        final Media media;
        final Peer caller;
        List<Peer> recipients;
        Peer callee;
        Instant deadline = Instant.now().plus(RING_TIME);
        boolean offered;
        boolean answered;
        int callerIce;
        int calleeIce;

        Call(UUID id, Media media, Peer caller, List<Peer> recipients) {
            this.id = id;
            this.media = media;
            this.caller = caller;
            this.recipients = recipients;
        }

        boolean isCaller(Peer peer) {
            return caller.id().equals(peer.id());
        }

        boolean includes(Peer peer) {
            return isCaller(peer) || recipients.stream().anyMatch(recipient -> recipient.id().equals(peer.id()));
        }
    }
}
