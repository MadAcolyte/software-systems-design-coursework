package phishing_simulation.com.phishing_simulation_system.domain.campaign;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;

/** Analyst-maintained summary. Observed employee actions remain on CampaignResult. */
// Hibernate creates these columns; the runtime database is selected through environment settings.
@SuppressWarnings("JpaDataSourceORMInspection")
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SimulationLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    // Hibernate reads and updates the optimistic-lock version through field access.
    @SuppressWarnings("unused")
    private long version;
    private Instant logStartTime;
    private Instant logEndTime;
    @Lob
    private String actionDescription;
    private String evidencePhotoUrl;
    private Integer lateralMovementSteps;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "result_id", nullable = false, unique = true)
    private CampaignResult result;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "analyst_id", nullable = false)
    private User analyst;

    public SimulationLog(CampaignResult result, User analyst) {
        this.result = Objects.requireNonNull(result, "Result is required");
        this.analyst = Objects.requireNonNull(analyst, "Analyst is required");
        if (!result.getCampaign().getAnalyst().sameIdentityAs(analyst)) {
            throw new IllegalArgumentException("Log analyst must match the campaign assignment");
        }
    }

    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public void markStart() { markStart(Instant.now()); }

    public void markStart(Instant time) {
        Objects.requireNonNull(time);
        if (time.isBefore(result.getCampaign().getCreatedAt())) {
            throw new IllegalArgumentException("Log cannot start before campaign creation");
        }
        if (logStartTime == null) { logStartTime = time; }
    }

    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public void markEnd() { markEnd(Instant.now()); }

    public void markEnd(Instant time) {
        Objects.requireNonNull(time);
        if (logStartTime == null || time.isBefore(logStartTime)) {
            throw new IllegalStateException("Start the log before ending it");
        }
        if (logEndTime == null) { logEndTime = time; }
    }

    public void updateDescription(String description, Integer lateralMovementSteps) {
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Description is required");
        }
        if (lateralMovementSteps != null && lateralMovementSteps < 0) {
            throw new IllegalArgumentException("Step count cannot be negative");
        }
        this.actionDescription = description;
        this.lateralMovementSteps = lateralMovementSteps;
    }

    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public void addEvidence(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("Evidence URL is required");
        }
        this.evidencePhotoUrl = url;
    }

    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public boolean isDataCompromised() { return result.getDataSubmittedAt() != null; }
    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public boolean isIncidentReported() { return result.getReportedAt() != null; }
}
