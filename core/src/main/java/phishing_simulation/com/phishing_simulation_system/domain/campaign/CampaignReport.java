package phishing_simulation.com.phishing_simulation_system.domain.campaign;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import java.time.Instant;
import java.util.Objects;

// Hibernate creates these columns; the runtime database is selected through environment settings.
@SuppressWarnings("JpaDataSourceORMInspection")
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(uniqueConstraints = @UniqueConstraint(columnNames = "campaign_id"))
public class CampaignReport {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    // Hibernate reads and updates the optimistic-lock version through field access.
    @SuppressWarnings("unused")
    private long version;
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "campaign_id", nullable = false)
    private Campaign campaign;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "analyst_id", nullable = false)
    private User analyst;
    @Column(nullable = false)
    private String title;
    @Lob
    private String findings;
    @Lob
    private String recommendations;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant updatedAt;
    private Instant publishedAt;

    public CampaignReport(Campaign campaign, User analyst, String title, String findings,
                          String recommendations, Instant now) {
        this.campaign = Objects.requireNonNull(campaign);
        this.analyst = Objects.requireNonNull(analyst);
        this.createdAt = Objects.requireNonNull(now);
        update(title, findings, recommendations, now);
    }

    public void update(String title, String findings, String recommendations, Instant now) {
        if (publishedAt != null) {
            throw new IllegalStateException("A published report cannot be edited.");
        }
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Report title is required.");
        }
        this.title = title.strip();
        this.findings = Objects.toString(findings, "").strip();
        this.recommendations = Objects.toString(recommendations, "").strip();
        this.updatedAt = Objects.requireNonNull(now);
    }

    public void publish(Instant now) {
        if (findings == null || findings.isBlank() || recommendations == null || recommendations.isBlank()) {
            throw new IllegalArgumentException("Findings and recommendations are required to publish.");
        }
        if (publishedAt == null) {
            publishedAt = Objects.requireNonNull(now);
            updatedAt = now;
        }
    }
}
