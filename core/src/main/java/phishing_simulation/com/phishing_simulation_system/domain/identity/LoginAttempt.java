package phishing_simulation.com.phishing_simulation_system.domain.identity;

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
public class LoginAttempt {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;
    @Column(nullable = false, updatable = false)
    private Instant attemptedAt;
    private String ipAddress;
    private String userAgent;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private LoginResult loginResult;

    public LoginAttempt(User user, Instant attemptedAt, LoginResult loginResult,
                        String ipAddress, String userAgent) {
        this.loginResult = Objects.requireNonNull(loginResult, "Login result is required");
        if (user == null && loginResult != LoginResult.INVALID_CREDENTIALS) {
            throw new IllegalArgumentException("Only an unknown-account failure may omit the user");
        }
        this.user = user;
        this.attemptedAt = Objects.requireNonNull(attemptedAt, "Attempt time is required");
        this.ipAddress = ipAddress;
        this.userAgent = userAgent;
    }

    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public boolean isSuccessful() { return loginResult == LoginResult.SUCCESS; }
}
