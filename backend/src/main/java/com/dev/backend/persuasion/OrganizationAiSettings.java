package com.dev.backend.persuasion;

import com.dev.backend.organization.Organization;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.util.Objects;

/**
 * The AI settings an organization saved. The organization's id is the primary key, so each
 * organization has at most one row and a row can never be shared between organizations.
 * An organization without a row uses the server defaults.
 */
@Entity
@Table(name = "organization_ai_settings")
public class OrganizationAiSettings {
    @Id
    @Column(name = "organization_id")
    private Long organizationId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id")
    private Organization organization;

    @Column(nullable = false)
    private String geminiModel;

    private int maxReplies;

    private int maxGenerationAttempts;

    protected OrganizationAiSettings() {
    }

    public OrganizationAiSettings(Organization organization, AiSettings settings) {
        this.organization = Objects.requireNonNull(organization, "Organization is required");
        change(settings);
    }

    public void change(AiSettings settings) {
        Objects.requireNonNull(settings, "Settings are required");
        this.geminiModel = settings.geminiModel();
        this.maxReplies = settings.maxReplies();
        this.maxGenerationAttempts = settings.maxGenerationAttempts();
    }

    public AiSettings toSettings() {
        return new AiSettings(geminiModel, maxReplies, maxGenerationAttempts);
    }
}
