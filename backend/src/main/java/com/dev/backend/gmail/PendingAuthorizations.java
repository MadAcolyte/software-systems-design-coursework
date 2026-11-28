package com.dev.backend.gmail;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Gmail authorizations that were started but not yet completed, keyed by their OAuth state value.
 * Each one expires and can be used once. They are kept in the database, so the start request and
 * Google's callback may be served by different backend processes.
 */
@Component
class PendingAuthorizations {
    private static final Duration LIFETIME = Duration.ofMinutes(10);

    private final PendingAuthorizationRepo attempts;
    private final Clock clock;

    @Autowired
    PendingAuthorizations(PendingAuthorizationRepo attempts) {
        this(attempts, Clock.systemUTC());
    }

    PendingAuthorizations(PendingAuthorizationRepo attempts, Clock clock) {
        this.attempts = attempts;
        this.clock = clock;
    }

    /** Records a new attempt and returns the unguessable state value that identifies it. */
    @Transactional
    String start(Long userId, Long organizationId, GmailConnectionPurpose purpose, String verifier) {
        Instant now = clock.instant();
        attempts.deleteExpired(now);

        String state = Pkce.randomUrlSafeToken();
        attempts.save(new PendingAuthorization(state, userId, organizationId, purpose, verifier,
                now.plus(LIFETIME)));
        return state;
    }

    /**
     * Removes the attempt before returning it, so every callback is single-use, including failed ones.
     * Runs in its own transaction: a later failure of the callback must not roll the removal back.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    PendingAuthorization consume(String state) {
        PendingAuthorization attempt = state == null ? null : attempts.findByState(state).orElse(null);
        boolean removedByThisCallback = attempt != null && attempts.deleteByState(state) == 1;
        if (!removedByThisCallback || attempt.isExpiredAt(clock.instant())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired Gmail authorization");
        }
        return attempt;
    }
}
