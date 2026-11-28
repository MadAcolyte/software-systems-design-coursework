package com.dev.backend.auth;

import com.dev.backend.user.User;
import com.dev.backend.user.UserRepo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AuthService {
    private static final int MAX_EMAIL_LENGTH = 254;
    private static final int MAX_PASSWORD_LENGTH = 1024;
    private static final int TOKEN_BYTES = 32;
    private static final Duration SESSION_LIFETIME = Duration.ofHours(1);

    private final UserRepo users;
    private final CredentialVerifier verifier = new CredentialVerifier(new PasswordHasher());
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();
    private final Clock clock;

    @Autowired
    public AuthService(UserRepo users) {
        this(users, Clock.systemUTC());
    }

    AuthService(UserRepo users, Clock clock) {
        this.users = users;
        this.clock = clock;
    }

    public Token login(String email, char[] password) {
        try {
            validateCredentials(email, password);
            User user = users.findByEmail(email.trim()).orElse(null);
            // The password is checked first so a deactivated account takes as long and answers the same.
            boolean signInAllowed = verifier.matches(user, password) && user.isActive();
            if (!signInAllowed) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
            }

            Instant now = clock.instant();
            user.setLastLoginAt(now);
            users.save(user);
            return createSession(user.getId(), now);
        } finally {
            if (password != null) {
                Arrays.fill(password, '\0');
            }
        }
    }

    private void validateCredentials(String email, char[] password) {
        if (email == null || email.isBlank() || email.length() > MAX_EMAIL_LENGTH
                || password == null || password.length == 0 || password.length > MAX_PASSWORD_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email and password are required");
        }
    }

    private Token createSession(Long userId, Instant now) {
        sessions.entrySet().removeIf(entry -> entry.getValue().isExpiredAt(now));
        byte[] tokenBytes = new byte[TOKEN_BYTES];
        random.nextBytes(tokenBytes);
        String accessToken = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
        Instant expiresAt = now.plus(SESSION_LIFETIME);
        sessions.put(accessToken, new Session(userId, expiresAt));
        return new Token(accessToken, "Bearer", expiresAt);
    }

    public User authenticate(String token) {
        Session session = sessions.get(token);
        if (session == null) {
            throw unauthorized();
        }
        if (session.isExpiredAt(clock.instant())) {
            sessions.remove(token);
            throw unauthorized();
        }
        // A user deactivated after signing in loses access on their next request.
        return users.findById(session.userId())
                .filter(User::isActive)
                .orElseThrow(AuthService::unauthorized);
    }

    public void logout(String token) {
        sessions.remove(token);
    }

    private static ResponseStatusException unauthorized() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid or expired token");
    }

    private record Session(Long userId, Instant expiresAt) {
        boolean isExpiredAt(Instant now) {
            return !expiresAt.isAfter(now);
        }
    }

    public record Token(String accessToken, String tokenType, Instant expiresAt) {
        @Override
        public String toString() {
            return "Token[redacted]";
        }
    }
}


