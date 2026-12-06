package com.rabi.matrimony.constants;

public enum InterestDirection {
    SENT("sender_profile_id", "receiver_profile_id"),
    RECEIVED("receiver_profile_id", "sender_profile_id");

    private final String owner;
    private final String other;

    InterestDirection(String owner, String other) {
        this.owner = owner;
        this.other = other;
    }
    public String owner() {
        return owner;
    }

    public String other() {
        return other;
    }
}
