package com.rabi.matrimony.constants;

public enum PlaceOfSupply {
    TAMIL_NADU("Tamil Nadu (33)"), KARNATAKA("Karnataka (29)");

    private final String label;

    PlaceOfSupply(String label) { this.label = label; }

    public String label() { return label; }
}
