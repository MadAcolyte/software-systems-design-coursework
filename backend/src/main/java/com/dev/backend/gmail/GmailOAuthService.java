package com.dev.backend.gmail;

import com.dev.backend.repository.GmailConnectionRepo;
import com.dev.backend.repository.UserRepo;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRole;
import com.google.api.client.auth.oauth2.TokenResponseException;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeRequestUrl;
import com.google.api.client.googleapis.auth.oauth2.GoogleTokenResponse;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;

@Service
public class GmailOAuthService {
    private static final Logger log = LoggerFactory.getLogger(GmailOAuthService.class);
    static final String SEND_SCOPE = "https://www.googleapis.com/auth/gmail.send";
    static final String READ_SCOPE = "https://www.googleapis.com/auth/gmail.readonly";
    private static final int MAX_SCOPE_LENGTH = 2048;

    private final GmailConnectionRepo connections;
    private final UserRepo users;
    private final GmailTokenCipher tokenCipher;
    private final GoogleAuthorizationCodeFlow flow;
    private final String redirectUri;
    private final PendingAuthorizations pending;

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
        this.pending = new PendingAuthorizations(clock);
    }

    /** Starts a single-use authorization for the organization's sender mailbox. */
    public String startAuthorization(User actor) {
        return startAuthorization(actor, GmailConnectionPurpose.SENDER);
    }

    /** Starts a single-use authorization for the given mailbox purpose of the engineer's organization. */
    public String startAuthorization(User actor, GmailConnectionPurpose purpose) {
        requireEngineer(actor);
        Long organizationId = actor.getOrganization().getId();
        requireNotConnected(organizationId, purpose);

        String verifier = Pkce.newVerifier();
        String state = pending.start(actor.getId(), organizationId, purpose, verifier);
        return buildAuthorizationUrl(state, verifier);
    }

    /** Consumes state before external effects; only encrypted refresh credentials are persisted. */
    @Transactional
    public void completeAuthorization(String code, String state, String error) {
        PendingAuthorizations.Attempt attempt = pending.consume(state);
        User actor = findInitiatingEngineer(attempt);
        requireAuthorizationCode(code, error);
        requireNotConnected(attempt.organizationId(), attempt.purpose());

        GoogleTokenResponse tokens = exchangeCode(code, attempt.verifier());
        saveConnection(actor, attempt.organizationId(), attempt.purpose(), tokens);
    }

    /** Removes the organization's sender connection so an engineer can authorize it again. */
    @Transactional
    public void disconnect(User actor) {
        disconnect(actor, GmailConnectionPurpose.SENDER);
    }

    /** Removes the organization's connection for one purpose, so an engineer can authorize it again. */
    @Transactional
    public void disconnect(User actor, GmailConnectionPurpose purpose) {
        requireEngineer(actor);
        GmailConnection connection = connections
                .findByOrganization_IdAndPurpose(actor.getOrganization().getId(), purpose)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Organization has no Gmail connection"));
        connections.delete(connection);
    }

    /** Reports, per purpose, whether the engineer's organization currently has a Gmail connection. */
    public java.util.Map<GmailConnectionPurpose, Boolean> connectionStatus(User actor) {
        requireEngineer(actor);
        Long organizationId = actor.getOrganization().getId();
        java.util.Map<GmailConnectionPurpose, Boolean> status =
                new java.util.EnumMap<>(GmailConnectionPurpose.class);
        for (GmailConnectionPurpose purpose : GmailConnectionPurpose.values()) {
            status.put(purpose, connections.findByOrganization_IdAndPurpose(organizationId, purpose).isPresent());
        }
        return status;
    }

    private String buildAuthorizationUrl(String state, String verifier) {
        GoogleAuthorizationCodeRequestUrl url = flow.newAuthorizationUrl()
                .setRedirectUri(redirectUri)
                .setState(state)
                .set("prompt", "consent");
        url.setCodeChallenge(Pkce.challengeFor(verifier));
        url.setCodeChallengeMethod(Pkce.CHALLENGE_METHOD);
        return url.build();
    }

    /** The user who started the attempt must still be an engineer of the same organization. */
    private User findInitiatingEngineer(PendingAuthorizations.Attempt attempt) {
        User actor = users.findById(attempt.userId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Initiating user no longer exists"));
        requireEngineer(actor);
        if (!attempt.organizationId().equals(actor.getOrganization().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Initiating user's organization changed");
        }
        return actor;
    }

    private void requireAuthorizationCode(String code, String error) {
        if (error != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Google authorization was declined or failed");
        }
        if (isBlank(code)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Google authorization code is required");
        }
    }

    /** Exchanges the code and requires send and read permissions plus offline access. */
    private GoogleTokenResponse exchangeCode(String code, String verifier) {
        GoogleTokenResponse tokens = requestTokens(code, verifier);
        requireRequiredScopes(tokens.getScope());
        requireRefreshToken(tokens.getRefreshToken());
        return tokens;
    }

    private GoogleTokenResponse requestTokens(String code, String verifier) {
        try {
            return flow.newTokenRequest(code)
                    .setRedirectUri(redirectUri)
                    .set("code_verifier", verifier)
                    .execute();
        } catch (TokenResponseException exception) {
            // Google rejected the exchange. Its body can contain credentials, so log only the safe
            // HTTP status and fixed error code (e.g. redirect_uri_mismatch, invalid_client).
            String errorCode = exception.getDetails() == null ? null : exception.getDetails().getError();
            log.warn("Gmail token exchange rejected by Google (HTTP {}){}",
                    exception.getStatusCode(), GoogleErrorCodes.suffix(errorCode));
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Google token exchange failed; start authorization again");
        } catch (IOException exception) {
            // Could not complete the call to Google (network, proxy or TLS); the type alone is safe to log.
            log.warn("Gmail token exchange could not reach Google ({})", exception.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Google token exchange failed; start authorization again");
        }
    }

    private void requireRequiredScopes(String scopes) {
        List<String> granted = scopes == null || scopes.length() > MAX_SCOPE_LENGTH
                ? List.of()
                : Arrays.asList(scopes.split(" "));
        if (!granted.contains(SEND_SCOPE) || !granted.contains(READ_SCOPE)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Gmail send and read permissions were not both granted");
        }
    }

    private void requireRefreshToken(String refreshToken) {
        if (isBlank(refreshToken)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Google did not provide offline access; start authorization again and grant consent");
        }
    }

    private void saveConnection(User actor, Long organizationId, GmailConnectionPurpose purpose,
                                GoogleTokenResponse tokens) {
        String encryptedRefreshToken = tokenCipher.encrypt(organizationId, tokens.getRefreshToken());
        GmailConnection connection = new GmailConnection(actor.getOrganization(), purpose, encryptedRefreshToken,
                tokens.getScope());
        try {
            // The database uniqueness constraint also protects simultaneous callbacks.
            connections.saveAndFlush(connection);
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Gmail connection could not be saved");
        }
    }

    private void requireEngineer(User actor) {
        boolean isEngineer = actor != null
                && actor.getId() != null
                && actor.getRole() == UserRole.CYBERSECURITY_ENGINEER;
        boolean hasOrganization = actor != null
                && actor.getOrganization() != null
                && actor.getOrganization().getId() != null;
        if (!isEngineer || !hasOrganization) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An organization engineer is required");
        }
    }

    private void requireNotConnected(Long organizationId, GmailConnectionPurpose purpose) {
        if (connections.findByOrganization_IdAndPurpose(organizationId, purpose).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Organization already has a Gmail connection");
        }
    }

    private static GoogleAuthorizationCodeFlow createFlow(GmailProperties properties) {
        if (isBlank(properties.getClientId()) || isBlank(properties.getClientSecret())
                || isBlank(properties.getRedirectUri())) {
            throw new IllegalArgumentException("Gmail OAuth client ID, secret and redirect URI are required");
        }
        return new GoogleAuthorizationCodeFlow.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance(),
                properties.getClientId(), properties.getClientSecret(), List.of(SEND_SCOPE, READ_SCOPE))
                .setAccessType("offline")
                .setRequestInitializer(GmailRequestSettings::apply)
                .build();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
