package phishing_simulation.com.phishing_simulation_system.domain.campaign;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import phishing_simulation.com.phishing_simulation_system.domain.identity.Organization;
import java.time.Instant;
import java.util.Objects;

/** Immutable evidence. Only the scoped repository appends events under the simulation lock. */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(name = "uq_event_sequence", columnNames = {"simulation_id", "sequenceNumber"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SimulationEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "simulation_id", nullable = false, updatable = false)
    private CampaignResult simulation;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false, updatable = false)
    private Organization organization;
    @Column(nullable = false, updatable = false)
    private long sequenceNumber;
    @Column(nullable = false, updatable = false)
    private Instant registeredAt;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false)
    private SimulationEventType type;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false)
    private EventDisposition disposition;
    @Enumerated(EnumType.STRING) @Column(nullable = false, updatable = false)
    private EventReason reason;
    @Column(length = 64, updatable = false)
    private String source;
    @Column(length = 255, updatable = false)
    private String deduplicationKey;

    public SimulationEvent(CampaignResult simulation, long sequenceNumber, Instant registeredAt,
                           SimulationEventType type, EventDisposition disposition, EventReason reason,
                           String source, String deduplicationKey) {
        this.simulation = Objects.requireNonNull(simulation);
        this.organization = simulation.getOrganization();
        if (sequenceNumber <= 0) throw new IllegalArgumentException("Positive sequence is required");
        this.sequenceNumber = sequenceNumber;
        this.registeredAt = Objects.requireNonNull(registeredAt);
        this.type = Objects.requireNonNull(type);
        this.disposition = Objects.requireNonNull(disposition);
        this.reason = Objects.requireNonNull(reason);
        validateSource(source, deduplicationKey);
        this.source = source;
        this.deduplicationKey = deduplicationKey;
    }

    public static void validateSource(String source, String key) {
        if (source != null && (source.isBlank() || source.length() > 64)
                || key != null && (key.isBlank() || key.length() > 255 || source == null))
            throw new IllegalArgumentException("Invalid event source or deduplication key");
    }

    @PreUpdate @PreRemove
    private void preventChange() { throw new IllegalStateException("Simulation events are append-only"); }
}
