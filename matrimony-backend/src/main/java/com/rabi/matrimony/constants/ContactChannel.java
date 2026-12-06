package com.rabi.matrimony.constants;

public enum ContactChannel {
    PHONE("phone number"), EMAIL("email address");

    private final String label;

    ContactChannel(String label) {
        this.label = label;
    }
    public String label() {
        return label;
    }
}
