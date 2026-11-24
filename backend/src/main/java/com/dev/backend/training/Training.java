package com.dev.backend.training;

import com.dev.backend.error.InvalidInputException;
import com.dev.backend.organization.Organization;
import com.dev.backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;

import java.time.Instant;
import java.util.Objects;

/**
 * Learning material an analyst publishes and assigns to employees.
 * The analyst who created it, and only within their organization, may read, edit and assign it.
 */
@Entity
@Table(name = "trainings")
@Getter
public class Training {
    @Id
    @GeneratedValue
    private Long id;
    @Version
    private long version;
    @Column(nullable = false)
    private String title;
    @Lob
    private String description;
    @Lob
    private String learningContent;
    private String materialUrl;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private boolean active = true;
    @ManyToOne(optional = false)
    @JoinColumn(name = "creator_id", nullable = false)
    private User creator;
    @ManyToOne(optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    protected Training() {
    }

    public Training(String title, String description, String learningContent, String materialUrl,
                    User creator, Instant createdAt) {
        this.creator = Objects.requireNonNull(creator, "Creator is required");
        this.organization = Objects.requireNonNull(creator.getOrganization(), "Creator organization is required");
        this.createdAt = Objects.requireNonNull(createdAt, "Creation time is required");
        updateMaterial(title, description, learningContent, materialUrl);
    }

    public void updateMaterial(String title, String description, String content, String url) {
        if (title == null || title.isBlank()) {
            throw new InvalidInputException("Training title is required");
        }
        if ((content == null || content.isBlank()) && (url == null || url.isBlank())) {
            throw new InvalidInputException("Learning content or a material URL is required");
        }
        this.title = title;
        this.description = description;
        this.learningContent = content;
        this.materialUrl = TrainingValidation.requireOptionalHttpUrl(url, "Material URL");
    }

    public void markAsInactive() {
        this.active = false;
    }

    public boolean isActive() {
        return active;
    }
}
