package phishing_simulation.com.phishing_simulation_system.domain.campaign;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;

/** Planned start and end of one campaign, independent of working hours. */
// Hibernate creates these columns; the runtime database is selected through environment settings.
@SuppressWarnings("JpaDataSourceORMInspection")
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CampaignSchedule {
    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;
    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    public CampaignSchedule(Instant startsAt, Instant endsAt) {
        this.startsAt = Objects.requireNonNull(startsAt, "Campaign start is required");
        this.endsAt = Objects.requireNonNull(endsAt, "Campaign end is required");
        if (!startsAt.isBefore(endsAt)) {
            throw new IllegalArgumentException("Campaign end must be after its start");
        }
    }

    /** The start is included; the end is excluded. */
    public boolean contains(Instant time) {
        Objects.requireNonNull(time, "Time is required");
        return !time.isBefore(startsAt) && time.isBefore(endsAt);
    }
}
