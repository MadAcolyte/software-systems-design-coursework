package phishing_simulation.com.phishing_simulation_system.desktop.common;

import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.TimeZone;
import static org.junit.jupiter.api.Assertions.*;

class CampaignTimeTest {
    @Test void winterSummerAndPrecisionRoundTripIndependentlyOfMachineZone() {
        TimeZone old = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            assertEquals(Instant.parse("2030-01-10T07:00:00Z"), CampaignTime.read(LocalDate.of(2030, 1, 10), "09:00"));
            assertEquals(Instant.parse("2030-07-10T06:00:00Z"), CampaignTime.read(LocalDate.of(2030, 7, 10), "09:00"));
            String instant = "2030-07-10T06:15:42.123456789Z";
            var local = CampaignTime.display(instant);
            assertEquals(Instant.parse(instant), CampaignTime.read(local.toLocalDate(), local.toLocalTime().toString()));
        } finally { TimeZone.setDefault(old); }
    }
    @Test void rejectsGapOverlapAndInvalidInputWithoutSilentlyChangingTime() {
        assertThrows(IllegalArgumentException.class, () -> CampaignTime.read(LocalDate.of(2026, 3, 29), "03:30"));
        assertThrows(IllegalArgumentException.class, () -> CampaignTime.read(LocalDate.of(2026, 10, 25), "03:30"));
        assertThrows(IllegalArgumentException.class, () -> CampaignTime.read(LocalDate.of(2026, 10, 25), "25:30"));
        assertThrows(IllegalArgumentException.class, () -> CampaignTime.read(null, "09:00"));
    }
}
