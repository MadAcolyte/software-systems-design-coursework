package com.dev.desktop.common;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Formats timestamps for tables and labels, in the organization's time zone. */
public final class DisplayDates {
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.of("Europe/Vilnius"));

    private DisplayDates() {}

    public static String format(Instant instant) {
        return instant == null ? "-" : DATE_FORMAT.format(instant);
    }
}
