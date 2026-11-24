package com.dev.desktop.user;

public enum UserRole {
    CYBERSECURITY_MANAGER("Manager"),
    CYBERSECURITY_ANALYST("Analyst"),
    CYBERSECURITY_ENGINEER("Engineer"),
    EMPLOYEE("Employee");

    private final String displayName;

    UserRole(String displayName) {
        this.displayName = displayName;
    }

    /** Short name shown to people, e.g. in the window title and the header badge. */
    public String displayName() {
        return displayName;
    }
}
