package com.dev.backend.auth;

import com.dev.backend.organization.Organization;
import com.dev.backend.user.User;
import com.dev.backend.user.UserRepo;
import com.dev.backend.user.UserRole;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/**
 * III etapas: an API request must not depend on state an earlier request left in the server
 * process memory. A token issued by one AuthService instance is accepted by a brand-new instance
 * (as after a restart or on a second container), because the session is read from the database.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class StatelessSessionTest {
    @Autowired UserRepo users;
    @Autowired UserSessionRepo sessions;
    @Autowired EntityManager entities;

    User manager;

    @BeforeEach
    void setUp() {
        Organization organization = new Organization(1L);
        entities.persist(organization);
        manager = new User(1L, "Mia", "Manager", "manager@example.com",
                new PasswordHasher().hash("secret".toCharArray()), null, Instant.now(),
                UserRole.CYBERSECURITY_MANAGER, organization);
        entities.persist(manager);
        entities.flush();
    }

    @Test
    void tokenFromOneInstanceIsAcceptedByAFreshInstance() {
        AuthService instanceThatSignedIn = new AuthService(users, sessions);
        String token = instanceThatSignedIn.login("manager@example.com", "secret".toCharArray()).accessToken();

        AuthService freshInstance = new AuthService(users, sessions);

        assertEquals(manager.getId(), freshInstance.authenticate(token).getId());
    }

    @Test
    void logoutOnOneInstanceRevokesTheTokenEverywhere() {
        AuthService first = new AuthService(users, sessions);
        AuthService second = new AuthService(users, sessions);
        String token = first.login("manager@example.com", "secret".toCharArray()).accessToken();

        second.logout(token);

        assertThrows(ResponseStatusException.class, () -> first.authenticate(token));
    }
}
