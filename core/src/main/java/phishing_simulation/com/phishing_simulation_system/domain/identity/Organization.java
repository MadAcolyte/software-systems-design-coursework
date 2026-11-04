package phishing_simulation.com.phishing_simulation_system.domain.identity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.util.Locale;
import java.util.Objects;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Organization {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true, updatable = false, length = 32)
    private String code;
    @Column(nullable = false)
    private String displayName;

    public Organization(String code, String displayName) {
        this.code = normalizeCode(code);
        if (displayName == null || displayName.isBlank()) throw new IllegalArgumentException("Display name is required");
        this.displayName = displayName.strip();
    }
    public static String normalizeCode(String code) {
        String normalized = Objects.requireNonNull(code, "Organization code is required").strip().toLowerCase(Locale.ROOT);
        if (!normalized.matches("[a-z0-9][a-z0-9-]{0,31}")) throw new IllegalArgumentException("Invalid organization code");
        return normalized;
    }
    public final boolean sameIdentityAs(Organization other) {
        return other != null && (this == other || getId() != null && getId().equals(other.getId()));
    }
    public final void requireSame(Organization other) {
        if (!sameIdentityAs(other)) throw new IllegalArgumentException("Relationships must belong to the same organization");
    }
}
