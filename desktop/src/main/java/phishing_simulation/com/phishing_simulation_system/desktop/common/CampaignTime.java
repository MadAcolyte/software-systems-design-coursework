package phishing_simulation.com.phishing_simulation_system.desktop.common;

import java.time.*;

/** Vilnius DST policy: reject gaps and overlaps; never silently shift or choose an offset. */
public final class CampaignTime {
    public static final ZoneId ZONE = ZoneId.of("Europe/Vilnius");
    private CampaignTime() {}
    public static Instant read(LocalDate date, String time) {
        if (date == null) throw new IllegalArgumentException("Choose both dates (Europe/Vilnius).");
        final LocalDateTime local;
        try {
            local = date.atTime(LocalTime.parse(time.strip()));
        }
        catch (RuntimeException e) {
            throw new IllegalArgumentException("Enter a valid time: HH:mm (optional seconds).");
        }
        var offsets = ZONE.getRules().getValidOffsets(local);
        if (offsets.size() != 1) throw new IllegalArgumentException(
                "This Europe/Vilnius time is skipped or ambiguous at a daylight-saving change. Choose another time.");
        return local.toInstant(offsets.getFirst());
    }
    public static ZonedDateTime display(String instant) {
        return Instant.parse(instant).atZone(ZONE);
    }
}
