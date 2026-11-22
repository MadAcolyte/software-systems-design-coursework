package com.dev.backend.gmail;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Gmail authorizations that were started but not yet completed, keyed by their OAuth state value.
 * Each one expires and can be used once. They live only in memory, so a restart means starting again.
 */
final class PendingAuthorizations {
    private static final Duration LIFETIME = Duration.ofMinutes(10);

    private final Clock clock;
    private final ConcurrentHashMap<String, Attempt> attempts = new ConcurrentHashMap<>();

    PendingAuthorizations(Clock clock) {
        this.clock = clock;
    }

    /** Records a new attempt and returns the unguessable state value that identifies it. */
    String start(Long userId, Long organizationId, GmailConnectionPurpose purpose, String verifier) {
        Instant now = clock.instant();
        attempts.entrySet().removeIf(entry -> entry.getValue().isExpiredAt(now));
        String state = Pkce.randomUrlSafeToken();
        attempts.put(state, new Attempt(userId, organizationId, purpose, verifier, now.plus(LIFETIME)));
        return state;
    }

    /** Removes the attempt before returning it, so every callback is single-use, including failed ones. */
    Attempt consume(String state) {
        Attempt attempt = state == null ? null : attempts.remove(state);
        if (attempt == null || attempt.isExpiredAt(clock.instant())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired Gmail authorization");
        }
        return attempt;
    }

    record Attempt(Long userId, Long organizationId, GmailConnectionPurpose purpose, String verifier,
                   Instant expiresAt) {
        boolean isExpiredAt(Instant time) {
            return !time.isBefore(expiresAt);
        }

        @Override
        public String toString() {
            return "Attempt[redacted]";
        }
    }
}
