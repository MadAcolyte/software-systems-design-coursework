package com.dev.backend.gmail;

import com.dev.backend.organization.Organization;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRepo;
import com.dev.backend.user.UserRole;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.http.GenericUrl;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GmailOAuthServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-17T12:00:00Z");
    private static final String SCOPE = GmailOAuthService.SEND_SCOPE + " " + GmailOAuthService.READ_SCOPE;
    private final GmailConnectionRepo connections = mock(GmailConnectionRepo.class);
    private final UserRepo users = mock(UserRepo.class);
    private final Clock clock = mock(Clock.class);
    private final User engineer = user(UserRole.CYBERSECURITY_ENGINEER, 1L);
    private final MockLowLevelHttpResponse response = new MockLowLevelHttpResponse()
            .setContentType("application/json");
    private final MockHttpTransport transport = new MockHttpTransport.Builder()
            .setLowLevelHttpResponse(response).build();
    private GmailTokenCipher cipher;
    private GmailOAuthService service;

    /** A pending-authorization repository backed by a map, so these unit tests need no database. */
    private static PendingAuthorizationRepo inMemoryAttempts() {
        Map<String, PendingAuthorization> stored = new HashMap<>();
        PendingAuthorizationRepo repo = mock(PendingAuthorizationRepo.class);
        when(repo.save(any())).thenAnswer(call -> {
            PendingAuthorization attempt = call.getArgument(0);
            stored.put(attempt.getState(), attempt);
            return attempt;
        });
        when(repo.findByState(anyString()))
                .thenAnswer(call -> Optional.ofNullable(stored.get(call.<String>getArgument(0))));
        when(repo.deleteByState(anyString()))
                .thenAnswer(call -> stored.remove(call.<String>getArgument(0)) == null ? 0 : 1);
        return repo;
    }

    @BeforeEach
    void setUp() {
        GmailProperties properties = new GmailProperties();
        properties.setClientId("test-client");
        properties.setClientSecret("test-secret");
        properties.setRedirectUri("http://localhost:8080/gmail/oauth/callback");
        properties.setTokenEncryptionKey("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=");
        cipher = new GmailTokenCipher(properties);
        GoogleAuthorizationCodeFlow flow = new GoogleAuthorizationCodeFlow.Builder(
                transport, GsonFactory.getDefaultInstance(), "test-client", "test-secret",
                List.of(GmailOAuthService.SEND_SCOPE, GmailOAuthService.READ_SCOPE))
                .setAccessType("offline").build();
        PendingAuthorizations pending = new PendingAuthorizations(inMemoryAttempts(), clock);
        service = new GmailOAuthService(properties, connections, users, cipher, flow, pending);
        when(clock.instant()).thenReturn(NOW);
        when(users.findById(1L)).thenReturn(Optional.of(engineer));
        when(connections.findByOrganization_IdAndPurpose(anyLong(), any())).thenReturn(Optional.empty());
        response.setContent("{\"access_token\":\"access-secret\",\"refresh_token\":\"refresh-secret\","
                + "\"token_type\":\"Bearer\",\"scope\":\"" + SCOPE + "\"}");
    }

    @Test
    void buildsGoogleConsentUrlWithOfflineAccessAndPkce() {
        GenericUrl url = new GenericUrl(service.startAuthorization(engineer, GmailConnectionPurpose.SENDER));

        assertEquals("accounts.google.com", url.getHost());
        assertEquals("test-client", url.getFirst("client_id"));
        assertEquals("offline", url.getFirst("access_type"));
        assertEquals("consent", url.getFirst("prompt"));
        assertEquals(SCOPE, url.getFirst("scope"));
        assertEquals("code", url.getFirst("response_type"));
        assertEquals("S256", url.getFirst("code_challenge_method"));
        assertEquals(43, url.getFirst("state").toString().length());
        assertEquals(43, url.getFirst("code_challenge").toString().length());
        assertEquals("http://localhost:8080/gmail/oauth/callback", url.getFirst("redirect_uri"));
        assertFalse(url.build().contains("test-secret"));
        assertNotEquals(url.getFirst("state"), new GenericUrl(service.startAuthorization(engineer, GmailConnectionPurpose.SENDER)).getFirst("state"));
    }

    @Test
    void exchangesCodeWithPkceAndStoresOnlyEncryptedRefreshToken() throws Exception {
        GenericUrl authorization = new GenericUrl(service.startAuthorization(engineer, GmailConnectionPurpose.SENDER));
        service.completeAuthorization("one-time-code", authorization.getFirst("state").toString(), null);

        ArgumentCaptor<GmailConnection> saved = ArgumentCaptor.forClass(GmailConnection.class);
        verify(connections).saveAndFlush(saved.capture());
        assertSame(engineer.getOrganization(), saved.getValue().getOrganization());
        assertEquals(SCOPE, saved.getValue().getGrantedScopes());
        assertNotEquals("refresh-secret", saved.getValue().getEncryptedRefreshToken());
        assertEquals("refresh-secret", cipher.decrypt(1L, saved.getValue().getEncryptedRefreshToken()));
        assertThrows(IllegalStateException.class,
                () -> cipher.decrypt(2L, saved.getValue().getEncryptedRefreshToken()));

        GenericUrl tokenForm = new GenericUrl("https://example.test/?"
                + transport.getLowLevelHttpRequest().getContentAsString());
        assertEquals("one-time-code", tokenForm.getFirst("code"));
        assertEquals("test-client", tokenForm.getFirst("client_id"));
        assertEquals("test-secret", tokenForm.getFirst("client_secret"));
        assertEquals(authorization.getFirst("redirect_uri"), tokenForm.getFirst("redirect_uri"));
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(
                        tokenForm.getFirst("code_verifier").toString().getBytes(StandardCharsets.US_ASCII)));
        assertEquals(authorization.getFirst("code_challenge"), challenge);
    }

    @Test
    void engineerDisconnectDeletesExistingConnection() {
        GmailConnection existing = new GmailConnection(engineer.getOrganization(), GmailConnectionPurpose.SENDER, "encrypted", SCOPE);
        when(connections.findByOrganization_IdAndPurpose(1L, GmailConnectionPurpose.SENDER)).thenReturn(Optional.of(existing));

        service.disconnect(engineer, GmailConnectionPurpose.SENDER);

        verify(connections).delete(existing);
    }

    @Test
    void disconnectRejectsMissingConnectionAndNonEngineers() {
        assertStatus(HttpStatus.CONFLICT, () -> service.disconnect(engineer, GmailConnectionPurpose.SENDER));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.disconnect(user(UserRole.EMPLOYEE, 1L), GmailConnectionPurpose.SENDER));
        verify(connections, never()).delete(any());
    }

    @Test
    void consumesSuccessfulAttemptExactlyOnce() {
        String state = state();
        service.completeAuthorization("code", state, null);
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.completeAuthorization("code", state, null));
        verify(connections, times(1)).saveAndFlush(any());
    }

    @Test
    void rejectsUnknownAndExpiredStatesBeforeTokenExchange() {
        for (String value : new String[]{null, "", "unknown"}) {
            assertStatus(HttpStatus.BAD_REQUEST, () -> service.completeAuthorization("code", value, null));
        }
        String state = state();
        when(clock.instant()).thenReturn(NOW.plusSeconds(600));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.completeAuthorization("code", state, null));
        assertNull(transport.getLowLevelHttpRequest());
        verify(connections, never()).saveAndFlush(any());
    }

    @Test
    void consentDenialConsumesStateWithoutCallingGoogle() {
        String state = state();
        assertStatus(HttpStatus.BAD_REQUEST,
                () -> service.completeAuthorization(null, state, "access_denied"));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.completeAuthorization("code", state, null));
        assertNull(transport.getLowLevelHttpRequest());
    }

    @Test
    void missingCodeConsumesStateWithoutCallingGoogle() {
        String state = state();
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.completeAuthorization(" ", state, null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.completeAuthorization("code", state, null));
        assertNull(transport.getLowLevelHttpRequest());
    }

    @ParameterizedTest
    @EnumSource(value = UserRole.class, names = "CYBERSECURITY_ENGINEER", mode = EnumSource.Mode.EXCLUDE)
    void onlyOrganizationEngineersCanStartAuthorization(UserRole role) {
        assertStatus(HttpStatus.FORBIDDEN, () -> service.startAuthorization(user(role, 1L), GmailConnectionPurpose.SENDER));
        verifyNoInteractions(connections);
    }

    @ParameterizedTest
    @EnumSource(value = UserRole.class, names = "CYBERSECURITY_ENGINEER", mode = EnumSource.Mode.EXCLUDE)
    void rejectsCallbackWhenInitiatorNoLongerHasEngineerRole(UserRole role) {
        String state = state();
        when(users.findById(1L)).thenReturn(Optional.of(user(role, 1L)));

        assertStatus(HttpStatus.FORBIDDEN, () -> service.completeAuthorization("code", state, null));
        assertNull(transport.getLowLevelHttpRequest());
        verify(connections, never()).saveAndFlush(any());
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.completeAuthorization("code", state, null));
    }

    @Test
    void rejectsMissingUserAndOrganization() {
        assertStatus(HttpStatus.FORBIDDEN, () -> service.startAuthorization(null, GmailConnectionPurpose.SENDER));
        assertStatus(HttpStatus.FORBIDDEN, () -> service.startAuthorization(
                new User(1L, null, null, null, null, null, null, UserRole.CYBERSECURITY_ENGINEER), GmailConnectionPurpose.SENDER));
        verifyNoInteractions(connections);
    }

    @Test
    void rechecksInitiatingUsersExistenceRoleAndOrganization() {
        for (Optional<User> changed : List.of(Optional.<User>empty(),
                Optional.of(user(UserRole.EMPLOYEE, 1L)),
                Optional.of(user(UserRole.CYBERSECURITY_ENGINEER, 2L)))) {
            String state = state();
            when(users.findById(1L)).thenReturn(changed);
            assertStatus(HttpStatus.FORBIDDEN, () -> service.completeAuthorization("code", state, null));
        }
        assertNull(transport.getLowLevelHttpRequest());
        verify(connections, never()).saveAndFlush(any());
    }

    @Test
    void refusesToOverwriteAnExistingConnectionAtStartOrCallback() {
        GmailConnection existing = new GmailConnection(engineer.getOrganization(), GmailConnectionPurpose.SENDER, "encrypted", SCOPE);
        String state = state();
        when(connections.findByOrganization_IdAndPurpose(1L, GmailConnectionPurpose.SENDER)).thenReturn(Optional.of(existing));

        assertStatus(HttpStatus.CONFLICT, () -> service.startAuthorization(engineer, GmailConnectionPurpose.SENDER));
        assertStatus(HttpStatus.CONFLICT, () -> service.completeAuthorization("code", state, null));
        assertNull(transport.getLowLevelHttpRequest());
        verify(connections, never()).saveAndFlush(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"access_token\":\"secret\",\"scope\":\"https://www.googleapis.com/auth/gmail.send\"}",
            "{\"refresh_token\":\"secret\",\"scope\":\"other-scope\"}",
            "{\"refresh_token\":\"secret\"}"
    })
    void rejectsMissingOfflineAccessAndInsufficientScope(String tokenResponse) {
        response.setContent(tokenResponse);
        String state = state();
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.completeAuthorization("code", state, null));
        verify(connections, never()).saveAndFlush(any());
    }

    @Test
    void doesNotExposeGoogleErrorBodyAndConsumesFailedAttempt() {
        response.setStatusCode(400).setContent(
                "{\"error\":\"invalid_grant\",\"error_description\":\"secret-provider-details\"}");
        String state = state();
        ResponseStatusException error = assertStatus(HttpStatus.BAD_GATEWAY,
                () -> service.completeAuthorization("code", state, null));
        assertFalse(error.getReason().contains("secret-provider-details"));
        assertNull(error.getCause());
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.completeAuthorization("code", state, null));
        verify(connections, never()).saveAndFlush(any());
    }

    @Test
    void concurrentInsertConflictDoesNotReturnDatabaseDetails() {
        when(connections.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("database-details"));
        String state = state();
        ResponseStatusException error = assertStatus(HttpStatus.CONFLICT,
                () -> service.completeAuthorization("code", state, null));
        assertFalse(error.getReason().contains("database-details"));
        assertNull(error.getCause());
    }

    private String state() {
        return new GenericUrl(service.startAuthorization(engineer, GmailConnectionPurpose.SENDER)).getFirst("state").toString();
    }

    private static ResponseStatusException assertStatus(HttpStatus status, Runnable action) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, action::run);
        assertEquals(status, error.getStatusCode());
        return error;
    }

    private static User user(UserRole role, Long organizationId) {
        return new User(1L, "Test", "User", "test@example.com", null, null, null,
                role, new Organization(organizationId));
    }
}