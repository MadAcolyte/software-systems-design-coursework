package com.dev.backend.gmail;

import com.dev.backend.repository.GmailConnectionRepo;
import com.google.api.client.googleapis.auth.oauth2.GoogleRefreshTokenRequest;
import com.google.api.client.googleapis.auth.oauth2.GoogleTokenResponse;
import com.google.api.client.auth.oauth2.TokenResponseException;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

@Service
public class GmailTokenService {
    private final GmailConnectionRepo connections;
    private final GmailTokenCipher tokenCipher;
    private final HttpTransport transport;
    private final String clientId;
    private final String clientSecret;

    @Autowired
    public GmailTokenService(GmailProperties properties, GmailConnectionRepo connections,
                             GmailTokenCipher tokenCipher) {
        this(properties, connections, tokenCipher, new NetHttpTransport());
    }

    GmailTokenService(GmailProperties properties, GmailConnectionRepo connections,
                      GmailTokenCipher tokenCipher, HttpTransport transport) {
        this.connections = connections;
        this.tokenCipher = tokenCipher;
        this.transport = transport;
        this.clientId = properties.getClientId();
        this.clientSecret = properties.getClientSecret();
    }

    /**
     * Obtains a fresh access token without caching or persisting it; call once per sending batch.
     * The caller must first authorize access to the organization. Tokens stay inside the backend.
     */
    public String getAccessToken(Long organizationId) {
        return getAccessToken(organizationId, GmailConnectionPurpose.SENDER);
    }

    public String getAccessToken(Long organizationId, GmailConnectionPurpose purpose) {
        if (organizationId == null) {
            throw new IllegalArgumentException("Organization ID is required");
        }
        GmailConnection connection = connections.findByOrganization_IdAndPurpose(organizationId, purpose)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Organization has no Gmail connection"));
        String refreshToken = tokenCipher.decrypt(organizationId, connection.getEncryptedRefreshToken());
        GoogleTokenResponse tokens;
        try {
            tokens = new GoogleRefreshTokenRequest(transport, GsonFactory.getDefaultInstance(),
                    refreshToken, clientId, clientSecret)
                    .setRequestInitializer(request -> {
                        GmailRequestSettings.apply(request);
                        request.setFollowRedirects(false);
                    }).execute();
        } catch (TokenResponseException exception) {
            // Google errors can contain credentials; keep only the error code and never chain the exception.
            String code = exception.getDetails() == null ? null : exception.getDetails().getError();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Google access token refresh failed" + GoogleErrorCodes.suffix(code));
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Google access token refresh failed");
        }
        if (tokens == null || tokens.getAccessToken() == null || tokens.getAccessToken().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Google did not provide an access token");
        }
        return tokens.getAccessToken();
    }
}
