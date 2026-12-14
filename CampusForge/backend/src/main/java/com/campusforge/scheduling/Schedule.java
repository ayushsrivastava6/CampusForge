package com.campusforge.scheduling;

public enum Schedule {
    UNSPECIFIED("unspecified"),
    FLEXIBLE("flexible"),
    WEEKDAY_DAYTIME("weekday daytime"),
    WEEKDAY_EVENINGS("weekday evenings"),
    WEEKENDS("weekends");

    private final String label;

    Schedule(String label) {
        this.label = label;
    }

    public boolean matches(Schedule other) {
        return this == other && this != UNSPECIFIED && this != FLEXIBLE;
    }

    public String label() {
        return label;
    }
}
