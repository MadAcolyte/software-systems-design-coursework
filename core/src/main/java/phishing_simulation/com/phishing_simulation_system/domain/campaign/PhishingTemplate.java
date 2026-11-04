package phishing_simulation.com.phishing_simulation_system.domain.campaign;

import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.Organization;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Objects;
// The backend migration owns the schema; shared annotations describe its mapping.
@SuppressWarnings("JpaDataSourceORMInspection")
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PhishingTemplate {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false, updatable = false)
    private Organization organization;
    @Column(unique = true, updatable = false)
    private String seedKey;
    @Lob private String scenario;
    @Lob private String persona;

    private String title;
    private String subjectLine;
    @Lob
    private String bodyHtml;
    private String fakeLandingPageUrl;
    private int complexityLevel;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "manager_id", nullable = false)
    private User manager;

    public void configureDemo(String seedKey, String scenario, String persona) {
        if (this.seedKey != null) throw new IllegalStateException("Seed metadata already assigned");
        this.seedKey = requireText(seedKey, "Seed key");
        this.scenario = requireText(scenario, "Scenario");
        this.persona = requireText(persona, "Persona");
    }
    @PrePersist @PreUpdate
    private void validateOwnership() {
        Objects.requireNonNull(organization, "Organization is required").requireSame(manager.getOrganization());
    }

    public PhishingTemplate(String title, String subjectLine, String bodyHtml,
                            String landingPageUrl, int complexityLevel, User manager) {
        this.title = requireText(title, "Template title");
        this.subjectLine = requireText(subjectLine, "Subject line");
        this.bodyHtml = requireText(bodyHtml, "Template body");
        this.fakeLandingPageUrl = landingPageUrl;
        this.complexityLevel = requirePositiveComplexity(complexityLevel);
        this.manager = Objects.requireNonNull(manager, "Manager is required");
        this.organization = Objects.requireNonNull(manager.getOrganization(), "Organization is required");
    }

    public void updateDetails(String title, String subjectLine, String bodyHtml, String landingPageUrl) {
        updateDetails(title, subjectLine, bodyHtml, landingPageUrl, complexityLevel);
    }

    public void updateDetails(String title, String subjectLine, String bodyHtml,
                              String landingPageUrl, int complexityLevel) {
        String validTitle = requireText(title, "Template title");
        String validSubject = requireText(subjectLine, "Subject line");
        String validBody = requireText(bodyHtml, "Template body");
        int validComplexity = requirePositiveComplexity(complexityLevel);

        this.title = validTitle;
        this.subjectLine = validSubject;
        this.bodyHtml = validBody;
        this.fakeLandingPageUrl = landingPageUrl;
        this.complexityLevel = validComplexity;
    }

    public boolean sameIdentityAs(PhishingTemplate other) {
        return other != null && (this == other || id != null && id.equals(other.getId()));
    }

    private static String requireText(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value.strip();
    }

    private static int requirePositiveComplexity(int complexityLevel) {
        if (complexityLevel < 1) {
            throw new IllegalArgumentException("Complexity must be positive");
        }
        return complexityLevel;
    }
}
