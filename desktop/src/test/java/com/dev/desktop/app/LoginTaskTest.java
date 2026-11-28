package com.dev.desktop.app;

import com.dev.desktop.auth.AuthApiClient;
import com.dev.desktop.auth.AuthenticatedUser;
import com.dev.desktop.auth.AuthenticationException;
import com.dev.desktop.auth.LoginSession;
import com.dev.desktop.auth.UserRole;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class LoginTaskTest {
    private final LoginSession session = new LoginSession("a".repeat(43), Instant.now().plusSeconds(60));
    private final AuthenticatedUser profile = new AuthenticatedUser(1, "Jan", "Kowalski", "user@example.com",
            UserRole.EMPLOYEE);

    @Test
    void logsInBeforeLoadingVerifiedProfile() throws Exception {
        AuthApiClient client = new AuthApiClient() {
            private boolean loggedIn;

            @Override
            public LoginSession login(String email, String password) {
                assertEquals("user@example.com", email);
                assertEquals("secret", password);
                loggedIn = true;
                return session;
            }

            @Override
            public AuthenticatedUser me(LoginSession loginSession) {
                assertTrue(loggedIn);
                assertSame(session, loginSession);
                return profile;
            }
        };
        LoginTask task = new LoginTask(client, "user@example.com", "secret");

        LoginTask.Result result = task.call();
        assertSame(session, result.session());
        assertSame(profile, result.profile());
    }

    @Test
    void doesNotLoadProfileAfterFailedLogin() {
        AuthenticationException failure = new AuthenticationException("Invalid email or password.");
        AuthApiClient client = new AuthApiClient() {
            @Override
            public LoginSession login(String email, String password) throws AuthenticationException {
                throw failure;
            }

            @Override
            public AuthenticatedUser me(LoginSession loginSession) {
                fail("Profile must not be requested after failed login");
                return null;
            }
        };
        LoginTask task = new LoginTask(client, "user@example.com", "wrong");

        assertSame(failure, assertThrows(AuthenticationException.class, task::call));
    }

    @Test
    void failsLoginFlowWhenProfileCannotBeLoaded() {
        AuthenticationException failure = new AuthenticationException("Your session has expired. Please sign in again.");
        AuthApiClient client = new AuthApiClient() {
            @Override
            public LoginSession login(String email, String password) {
                return session;
            }

            @Override
            public AuthenticatedUser me(LoginSession loginSession) throws AuthenticationException {
                throw failure;
            }
        };
        LoginTask task = new LoginTask(client, "user@example.com", "secret");

        assertSame(failure, assertThrows(AuthenticationException.class, task::call));
    }
}
