package phishing_simulation.com.phishing_simulation_system.service.auth;

import phishing_simulation.com.phishing_simulation_system.domain.identity.LoginAttempt;
import phishing_simulation.com.phishing_simulation_system.domain.identity.LoginResult;

import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.repository.LoginAttemptRepository;
import phishing_simulation.com.phishing_simulation_system.domain.repository.UserRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

public class AuthService {
    private final UserRepository users;
    private final LoginAttemptRepository attempts;
    private final CredentialVerifier verifier;
    private final SessionContext session;
    private final Clock clock;

    public AuthService(UserRepository users, LoginAttemptRepository attempts, PasswordHasher passwords,
                       SessionContext session, Clock clock) {
        this.users = Objects.requireNonNull(users, "User repository is required");
        this.attempts = Objects.requireNonNull(attempts, "Login attempt repository is required");
        this.verifier = new CredentialVerifier(passwords);
        this.session = Objects.requireNonNull(session, "Session context is required");
        this.clock = Objects.requireNonNull(clock, "Clock is required");
    }

    public LoginResult login(String email, char[] password) {
        session.clear();
        String normalized = email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
        Optional<User> found = normalized.isBlank() ? Optional.empty() : users.findByEmail(normalized);
        User user = found.orElse(null);
        Instant now = clock.instant();

        LoginResult result = verifier.verify(user, password);
        if (result == LoginResult.SUCCESS) {
            user.recordLogin(now);
            users.save(user);
            session.authenticate(user);
        }
        attempts.save(new LoginAttempt(user, now, result, null, null));
        return result;
    }

    public void logout() {
        session.clear();
    }

    public Optional<AuthenticatedUser> currentUser() {
        return session.currentUser();
    }
}
