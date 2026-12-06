package com.rabi.matrimony.constants;

public enum Gender {
    FEMALE(18), MALE(21);

    private final int minimumAge;

    Gender(int minimumAge) { this.minimumAge = minimumAge; }

    public int minimumAge() { return minimumAge; }
}
