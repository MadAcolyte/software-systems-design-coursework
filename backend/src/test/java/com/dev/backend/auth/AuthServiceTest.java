package com.dev.backend.auth;

import com.dev.backend.user.User;
import com.dev.backend.user.UserRepo;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthServiceTest {
    private final UserRepo users = mock(UserRepo.class);
    private final Clock clock = mock(Clock.class);
    private final Instant now = Instant.parse("2026-11-11T10:00:00Z");
    private final UserSessionRepo sessions = inMemorySessions();
    private final AuthService auth = new AuthService(users, sessions, clock);

    /** A session repository backed by a map, so these unit tests need no database. */
    private static UserSessionRepo inMemorySessions() {
        Map<String, UserSession> stored = new HashMap<>();
        UserSessionRepo repo = mock(UserSessionRepo.class);
        when(repo.save(any())).thenAnswer(call -> {
            UserSession session = call.getArgument(0);
            stored.put(session.getTokenHash(), session);
            return session;
        });
        when(repo.findByTokenHash(anyString()))
                .thenAnswer(call -> Optional.ofNullable(stored.get(call.<String>getArgument(0))));
        doAnswer(call -> stored.remove(call.<String>getArgument(0))).when(repo).deleteByTokenHash(anyString());
        return repo;
    }

    @Test
    void storesOnlyTheTokenHash() {
        existingUser();
        var token = auth.login("user@example.com", "secret".toCharArray());
        verify(sessions).save(argThat(session -> session.getTokenHash().length() == 64
                && !session.getTokenHash().equals(token.accessToken())));
    }

    @Test
    void invalidInputIsRejectedAndPasswordIsCleared() {
        char[] password = "secret".toCharArray();
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> auth.login(" ", password)).getStatusCode().value());
        assertArrayEquals(new char[6], password);
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> auth.login("user@example.com", null)).getStatusCode().value());
        char[] tooLong = new char[1025];
        java.util.Arrays.fill(tooLong, 'x');
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> auth.login("user@example.com", tooLong)).getStatusCode().value());
        assertArrayEquals(new char[1025], tooLong);
        verifyNoInteractions(users);
    }

    @Test
    void tokenRemainsValidImmediatelyBeforeExpiry() {
        User user = existingUser();
        var token = auth.login(" user@example.com ", "secret".toCharArray());
        when(clock.instant()).thenReturn(token.expiresAt().minusNanos(1));
        assertSame(user, auth.authenticate(token.accessToken()));
    }

    @Test
    void failedPasswordVerificationClearsPassword() {
        existingUser();
        char[] password = "wrong".toCharArray();
        assertThrows(ResponseStatusException.class, () -> auth.login("user@example.com", password));
        assertArrayEquals(new char[5], password);
    }
    private User existingUser() {
        when(clock.instant()).thenReturn(now);
        User user = new User(1L, "Name", "Surname", "user@example.com",
                new PasswordHasher().hash("secret".toCharArray()), null, now, null);
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(users.findById(1L)).thenReturn(Optional.of(user));
        return user;
    }

    @Test
    void loginAuthenticatesAndLogoutRevokesToken() {
        User user = existingUser();
        char[] password = "secret".toCharArray();
        var token = auth.login(user.getEmail(), password);
        assertEquals("Bearer", token.tokenType());
        assertFalse(token.toString().contains(token.accessToken()));
        assertEquals(now.plusSeconds(3600), token.expiresAt());
        assertArrayEquals(new char[6], password);
        assertSame(user, auth.authenticate(token.accessToken()));
        assertEquals(now, user.getLastLoginAt());
        auth.logout(token.accessToken());
        assertEquals(401, assertThrows(ResponseStatusException.class,
                () -> auth.authenticate(token.accessToken())).getStatusCode().value());
    }

    @Test
    void rejectsWrongPasswordAndUnknownEmail() {
        existingUser();
        assertEquals(401, assertThrows(ResponseStatusException.class,
                () -> auth.login("user@example.com", "wrong".toCharArray())).getStatusCode().value());
        assertEquals(401, assertThrows(ResponseStatusException.class,
                () -> auth.login("missing@example.com", "secret".toCharArray())).getStatusCode().value());
        verify(users, never()).save(any());
    }

    @Test
    void expiresAtExactDeadlineAndRejectsDeletedUser() {
        User user = existingUser();
        var token = auth.login(user.getEmail(), "secret".toCharArray());
        when(users.findById(1L)).thenReturn(Optional.empty());
        assertThrows(ResponseStatusException.class, () -> auth.authenticate(token.accessToken()));
        when(users.findById(1L)).thenReturn(Optional.of(user));
        when(clock.instant()).thenReturn(token.expiresAt());
        assertThrows(ResponseStatusException.class, () -> auth.authenticate(token.accessToken()));
    }

    @Test
    void filterRejectsMissingTokenAndSuppliesTrustedPrincipal() throws Exception {
        User user = existingUser();
        BearerAuthFilter filter = new BearerAuthFilter(auth);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/users");
        MockHttpServletResponse rejected = new MockHttpServletResponse();
        filter.doFilter(request, rejected, (req, res) -> fail("Must not reach endpoint"));
        assertEquals(401, rejected.getStatus());
        assertEquals("Bearer", rejected.getHeader("WWW-Authenticate"));
        request.addHeader("Authorization", "Bearer " + auth.login(user.getEmail(), "secret".toCharArray()).accessToken());
        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
            assertSame(user, SecurityContextHolder.getContext().getAuthentication().getPrincipal());
            assertEquals("1", ((jakarta.servlet.http.HttpServletRequest) req).getUserPrincipal().getName());
        });
    }
}

