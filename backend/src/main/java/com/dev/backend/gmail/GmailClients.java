package com.dev.backend.gmail;

import com.google.api.client.http.HttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.gmail.Gmail;
import org.springframework.web.server.ResponseStatusException;

import java.util.function.Function;

/** Builds a Gmail client for one organization mailbox, with the request settings shared by all callers. */
final class GmailClients {
    /** Gmail's alias for the mailbox that the access token belongs to. */
    static final String AUTHENTICATED_USER = "me";
    private static final String NO_GMAIL_ACCESS = "Gmail access could not be obtained for this organization";

    private GmailClients() {
    }

    /**
     * Obtains an access token for the mailbox and returns a client that uses it. Token errors can contain
     * credentials, so they are never chained: {@code toFailure} receives only a safe message and returns the
     * exception the caller wants to throw (for example "not sent" for the sender, "read failed" for readers).
     */
    static Gmail connect(GmailTokenService tokens, HttpTransport transport, Long organizationId,
                         GmailConnectionPurpose purpose, Function<String, RuntimeException> toFailure) {
        String accessToken;
        try {
            accessToken = tokens.getAccessToken(organizationId, purpose);
        } catch (ResponseStatusException exception) {
            // GmailTokenService writes these reasons itself, so they hold no credentials.
            throw toFailure.apply(NO_GMAIL_ACCESS + ": " + exception.getReason());
        } catch (RuntimeException exception) {
            // For example, the refresh token cannot be decrypted after the encryption key changed.
            throw toFailure.apply(NO_GMAIL_ACCESS + " (" + exception.getClass().getSimpleName() + ")");
        }
        return create(transport, accessToken);
    }

    private static Gmail create(HttpTransport transport, String accessToken) {
        return new Gmail.Builder(transport, GsonFactory.getDefaultInstance(), request -> {
            request.getHeaders().setAuthorization("Bearer " + accessToken);
            GmailRequestSettings.apply(request);
            request.setFollowRedirects(false);
        }).setApplicationName("Phishing").build();
    }
}
