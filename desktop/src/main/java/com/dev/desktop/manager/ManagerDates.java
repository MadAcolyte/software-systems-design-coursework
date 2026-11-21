package com.dev.desktop.manager;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Shared by the manager and analyst screens. */
public final class ManagerDates {
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.of("Europe/Vilnius"));

    private ManagerDates() {}

    public static String format(Instant instant) {
        return instant == null ? "-" : DATE_FORMAT.format(instant);
    }
}
