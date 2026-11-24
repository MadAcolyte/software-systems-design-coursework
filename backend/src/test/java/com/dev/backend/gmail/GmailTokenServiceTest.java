package com.dev.backend.gmail;

import com.dev.backend.organization.Organization;
import com.dev.backend.repository.GmailConnectionRepo;
import com.google.api.client.http.GenericUrl;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GmailTokenServiceTest {
    private final GmailConnectionRepo connections = mock(GmailConnectionRepo.class);
    private final GmailProperties properties = new GmailProperties();
    private final MockLowLevelHttpResponse response = new MockLowLevelHttpResponse()
            .setContentType("application/json");
    private final MockHttpTransport transport = new MockHttpTransport.Builder()
            .setLowLevelHttpResponse(response).build();
    private GmailTokenCipher cipher;
    private GmailConnection connection;
    private GmailTokenService service;

    @BeforeEach
    void setUp() {
        properties.setClientId("test-client");
        properties.setClientSecret("client-secret");
        properties.setTokenEncryptionKey("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=");
        cipher = new GmailTokenCipher(properties);
        connection = new GmailConnection(new Organization(1L), GmailConnectionPurpose.SENDER, cipher.encrypt(1L, "refresh-secret"),
                GmailOAuthService.SEND_SCOPE);
        when(connections.findByOrganization_IdAndPurpose(1L, GmailConnectionPurpose.SENDER)).thenReturn(Optional.of(connection));
        response.setContent("{\"access_token\":\"access-secret\",\"token_type\":\"Bearer\",\"expires_in\":3600}");
        service = service(transport);
    }

    @Test
    void exchangesOrganizationRefreshTokenWithoutChangingStoredCredentials() throws Exception {
        String encrypted = connection.getEncryptedRefreshToken();

        assertEquals("access-secret", service.getAccessToken(1L, GmailConnectionPurpose.SENDER));

        MockLowLevelHttpRequest request = transport.getLowLevelHttpRequest();
        assertEquals("https://oauth2.googleapis.com/token", request.getUrl());
        GenericUrl form = new GenericUrl("https://example.test/?" + request.getContentAsString());
        assertEquals("refresh_token", form.getFirst("grant_type"));
        assertEquals("refresh-secret", form.getFirst("refresh_token"));
        assertEquals("test-client", form.getFirst("client_id"));
        assertEquals("client-secret", form.getFirst("client_secret"));
        assertEquals(encrypted, connection.getEncryptedRefreshToken());
        verify(connections).findByOrganization_IdAndPurpose(1L, GmailConnectionPurpose.SENDER);
        verifyNoMoreInteractions(connections);
    }

    @Test
    void obtainsANewAccessTokenOnEachCall() {
        assertEquals("access-secret", service.getAccessToken(1L, GmailConnectionPurpose.SENDER));
        response.setContent("{\"access_token\":\"next-access-secret\",\"token_type\":\"Bearer\"}");

        assertEquals("next-access-secret", service.getAccessToken(1L, GmailConnectionPurpose.SENDER));
    }

    @Test
    void rejectsMissingOrganizationBeforeRepositoryOrGoogleAccess() {
        assertThrows(IllegalArgumentException.class, () -> service.getAccessToken(null, GmailConnectionPurpose.SENDER));
        verifyNoInteractions(connections);
        assertNull(transport.getLowLevelHttpRequest());
    }

    @Test
    void rejectsAnOrganizationWithoutGmailBeforeCallingGoogle() {
        when(connections.findByOrganization_IdAndPurpose(2L, GmailConnectionPurpose.SENDER)).thenReturn(Optional.empty());

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.getAccessToken(2L, GmailConnectionPurpose.SENDER));

        assertEquals(HttpStatus.CONFLICT, error.getStatusCode());
        assertNull(transport.getLowLevelHttpRequest());
        verify(connections).findByOrganization_IdAndPurpose(2L, GmailConnectionPurpose.SENDER);
        verifyNoMoreInteractions(connections);
    }

    @Test
    void rejectsRefreshTokenCopiedFromAnotherOrganizationBeforeCallingGoogle() {
        when(connections.findByOrganization_IdAndPurpose(2L, GmailConnectionPurpose.SENDER)).thenReturn(Optional.of(
                new GmailConnection(new Organization(2L), GmailConnectionPurpose.SENDER, connection.getEncryptedRefreshToken(),
                        GmailOAuthService.SEND_SCOPE)));

        assertThrows(IllegalStateException.class, () -> service.getAccessToken(2L, GmailConnectionPurpose.SENDER));
        assertNull(transport.getLowLevelHttpRequest());
    }

    @Test
    void hidesGoogleErrorDetailsAndPreservesConnection() {
        response.setStatusCode(400).setContent("{\"error\":\"invalid_grant\","
                + "\"error_description\":\"refresh-secret client-secret access-secret\"}");

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.getAccessToken(1L, GmailConnectionPurpose.SENDER));

        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatusCode());
        assertEquals("Google access token refresh failed (invalid_grant)", error.getReason());
        assertNull(error.getCause());
        verify(connections).findByOrganization_IdAndPurpose(1L, GmailConnectionPurpose.SENDER);
        verifyNoMoreInteractions(connections);
    }

    @Test
    void hidesNetworkFailureDetails() {
        MockLowLevelHttpRequest failingRequest = new MockLowLevelHttpRequest() {
            @Override
            public MockLowLevelHttpResponse execute() throws IOException {
                throw new IOException("refresh-secret client-secret");
            }
        };
        service = service(new MockHttpTransport.Builder().setLowLevelHttpRequest(failingRequest).build());

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.getAccessToken(1L, GmailConnectionPurpose.SENDER));

        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatusCode());
        assertEquals("Google access token refresh failed", error.getReason());
        assertNull(error.getCause());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"token_type\":\"Bearer\"}",
            "{\"access_token\":\"\",\"token_type\":\"Bearer\"}",
            "{\"access_token\":\"   \",\"token_type\":\"Bearer\"}", "not-json"})
    void rejectsMissingBlankOrMalformedAccessTokens(String body) {
        response.setContent(body);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.getAccessToken(1L, GmailConnectionPurpose.SENDER));

        assertEquals(HttpStatus.BAD_GATEWAY, error.getStatusCode());
        assertNull(error.getCause());
    }

    private GmailTokenService service(HttpTransport httpTransport) {
        return new GmailTokenService(properties, connections, cipher, httpTransport);
    }
}
