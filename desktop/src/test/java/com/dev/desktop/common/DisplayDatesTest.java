package com.dev.desktop.common;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DisplayDatesTest {
    @Test
    void formatsDatesInVilniusOnBothSidesOfTheSpringClockChange() {
        assertEquals("-", DisplayDates.format(null));
        assertEquals("2026-03-29 02:59", DisplayDates.format(Instant.parse("2026-03-29T00:59:00Z")));
        assertEquals("2026-03-29 04:00", DisplayDates.format(Instant.parse("2026-03-29T01:00:00Z")));
    }
}
