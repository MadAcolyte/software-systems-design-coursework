package phishing_simulation.com.phishing_simulation_system.domain.training;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;

// Hibernate creates these columns; the runtime database is selected through environment settings.
@SuppressWarnings("JpaDataSourceORMInspection")
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Training {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    // Hibernate reads and updates the optimistic-lock version through field access.
    @SuppressWarnings("unused")
    private long version;
    @Column(nullable = false)
    private String title;
    @Lob
    private String description;
    @Lob
    private String learningContent;
    private String materialUrl;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "creator_id", nullable = false)
    private User creator;
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    private boolean active = true;

    public Training(String title, String description, String learningContent, String materialUrl,
                    User creator, Instant createdAt) {
        updateMaterial(title, description, learningContent, materialUrl);
        this.creator = Objects.requireNonNull(creator, "Creator is required");
        this.createdAt = Objects.requireNonNull(createdAt, "Creation time is required");
    }

    public void updateMaterial(String title, String description, String content, String url) {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Training title is required");
        }
        if ((content == null || content.isBlank()) && (url == null || url.isBlank())) {
            throw new IllegalArgumentException("Learning content or a material URL is required");
        }
        this.title = title;
        this.description = description;
        this.learningContent = content;
        this.materialUrl = url;
    }

    public void markAsInactive() { active = false; }

    public boolean sameIdentityAs(Training other) {
        return other != null && (this == other || id != null && id.equals(other.getId()));
    }
}
