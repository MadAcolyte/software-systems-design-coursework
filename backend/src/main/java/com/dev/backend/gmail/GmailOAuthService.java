package com.dev.backend.gmail;

import com.dev.backend.repository.GmailConnectionRepo;
import com.dev.backend.repository.UserRepo;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeRequestUrl;
import com.google.api.client.googleapis.auth.oauth2.GoogleTokenResponse;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class GmailOAuthService {
    static final String SEND_SCOPE = "https://www.googleapis.com/auth/gmail.send";
    private static final Duration AUTHORIZATION_LIFETIME = Duration.ofMinutes(10);

    private final GmailConnectionRepo connections;
    private final UserRepo users;
    private final GmailTokenCipher tokenCipher;
    private final GoogleAuthorizationCodeFlow flow;
    private final String redirectUri;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    // In-progress attempts are process-local; restarting requires starting authorization again.
    private final ConcurrentHashMap<String, AuthorizationAttempt> attempts = new ConcurrentHashMap<>();

    @Autowired
    public GmailOAuthService(GmailProperties properties, GmailConnectionRepo connections,
                             UserRepo users, GmailTokenCipher tokenCipher) {
        this(properties, connections, users, tokenCipher, createFlow(properties), Clock.systemUTC());
    }

    GmailOAuthService(GmailProperties properties, GmailConnectionRepo connections,
                      UserRepo users, GmailTokenCipher tokenCipher,
                      GoogleAuthorizationCodeFlow flow, Clock clock) {
        this.connections = connections;
        this.users = users;
        this.tokenCipher = tokenCipher;
        this.flow = flow;
        this.redirectUri = properties.getRedirectUri();
        this.clock = clock;
    }

    /** Starts an organization-scoped, single-use authorization attempt for an engineer. */
    public String startAuthorization(User actor) {
        requireEngineer(actor);
        requireNotConnected(actor.getOrganization().getId());
        Instant now = clock.instant();
        attempts.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().expiresAt()));
        String state = randomToken();
        String verifier = randomToken();
        GoogleAuthorizationCodeRequestUrl url = flow.newAuthorizationUrl()
                .setRedirectUri(redirectUri).setState(state).set("prompt", "consent");
        url.setCodeChallenge(codeChallenge(verifier));
        url.setCodeChallengeMethod("S256");
        attempts.put(state, new AuthorizationAttempt(actor.getId(), actor.getOrganization().getId(),
                verifier, now.plus(AUTHORIZATION_LIFETIME)));
        return url.build();
    }

    /** Consumes state before external effects; only encrypted refresh credentials are persisted. */
    @Transactional
    public void completeAuthorization(String code, String state, String error) {
        AuthorizationAttempt attempt = consumeAttempt(state);
        User actor = users.findById(attempt.userId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Initiating user no longer exists"));
        requireEngineer(actor);
        if (!attempt.organizationId().equals(actor.getOrganization().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Initiating user's organization changed");
        }
        if (error != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Google authorization was declined or failed");
        }
        if (code == null || code.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Google authorization code is required");
        }
        requireNotConnected(attempt.organizationId());
        GoogleTokenResponse tokens = exchangeCode(code, attempt.verifier());
        String encrypted = tokenCipher.encrypt(attempt.organizationId(), tokens.getRefreshToken());
        GmailConnection connection = new GmailConnection(actor.getOrganization(), encrypted, tokens.getScope());
        try {
            // The database uniqueness constraint also protects simultaneous callbacks.
            connections.saveAndFlush(connection);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Gmail connection could not be saved");
        }
    }

    private AuthorizationAttempt consumeAttempt(String state) {
        // Atomic removal makes every callback single-use, including failed callbacks.
        AuthorizationAttempt attempt = state == null ? null : attempts.remove(state);
        if (attempt == null || !clock.instant().isBefore(attempt.expiresAt())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired Gmail authorization");
        }
        return attempt;
    }

    /** Exchanges the code and requires both sending permission and offline access. */
    private GoogleTokenResponse exchangeCode(String code, String verifier) {
        GoogleTokenResponse tokens;
        try {
            tokens = flow.newTokenRequest(code).setRedirectUri(redirectUri)
                    .set("code_verifier", verifier).execute();
        } catch (IOException exception) {
            // Google's response or exception can contain credentials; never expose or chain it.
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Google token exchange failed; start authorization again");
        }
        String scopes = tokens.getScope();
        if (scopes == null || scopes.length() > 2048
                || !Arrays.asList(scopes.split(" ")).contains(SEND_SCOPE)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Gmail sending permission was not granted");
        }
        if (tokens.getRefreshToken() == null || tokens.getRefreshToken().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Google did not provide offline access; start authorization again and grant consent");
        }
        return tokens;
    }

    private void requireEngineer(User actor) {
        if (actor == null || actor.getId() == null || actor.getRole() != UserRole.CYBERSECURITY_ENGINEER
                || actor.getOrganization() == null || actor.getOrganization().getId() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An organization engineer is required");
        }
    }

    private void requireNotConnected(Long organizationId) {
        if (connections.findByOrganization_Id(organizationId).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Organization already has a Gmail connection");
        }
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String codeChallenge(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable");
        }
    }

    private static GoogleAuthorizationCodeFlow createFlow(GmailProperties properties) {
        if (properties.getClientId() == null || properties.getClientId().isBlank()
                || properties.getClientSecret() == null || properties.getClientSecret().isBlank()
                || properties.getRedirectUri() == null || properties.getRedirectUri().isBlank()) {
            throw new IllegalArgumentException("Gmail OAuth client ID, secret and redirect URI are required");
        }
        return new GoogleAuthorizationCodeFlow.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance(),
                properties.getClientId(), properties.getClientSecret(), List.of(SEND_SCOPE))
                .setAccessType("offline")
                .setRequestInitializer(GmailRequestSettings::apply).build();
    }

    private record AuthorizationAttempt(Long userId, Long organizationId, String verifier, Instant expiresAt) {
        @Override
        public String toString() {
            return "AuthorizationAttempt[redacted]";
        }
    }
}