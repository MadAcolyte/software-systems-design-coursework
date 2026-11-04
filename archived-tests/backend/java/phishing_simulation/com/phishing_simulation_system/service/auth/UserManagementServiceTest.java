package phishing_simulation.com.phishing_simulation_system.service.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import phishing_simulation.com.phishing_simulation_system.domain.identity.AccountStatus;
import phishing_simulation.com.phishing_simulation_system.domain.identity.LoginAttempt;
import phishing_simulation.com.phishing_simulation_system.domain.identity.LoginResult;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaLoginAttemptRepository;
import phishing_simulation.com.phishing_simulation_system.infrastructure.jpa.JpaUserRepository;
import phishing_simulation.com.phishing_simulation_system.support.JpaTestDatabase;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class UserManagementServiceTest {
    private static final Instant NOW = Instant.parse("2026-10-06T12:00:00Z");

    private final JpaTestDatabase database = new JpaTestDatabase();
    private final JpaUserRepository repository = new JpaUserRepository(database.work());
    private final PasswordHasher hasher = new PasswordHasher();
    private final UserManagementService service = new UserManagementService(
            repository, hasher, Clock.fixed(NOW, ZoneOffset.UTC), database.organization());

    @AfterEach
    void closeDatabase() {
        database.close();
    }

    @Test
    void createsAndFiltersUsers() {
        User engineer = service.createUser("Ada Lovelace", " ADA@example.com ", "secret".toCharArray(),
                UserRole.CYBERSECURITY_ENGINEER, AccountStatus.ACTIVE);
        service.createUser("Grace Hopper", "grace@example.com", "secret".toCharArray(),
                UserRole.EMPLOYEE, AccountStatus.BLOCKED);

        assertEquals("ada@example.com", engineer.getEmail());
        assertEquals(NOW, engineer.getCreatedAt());
        assertTrue(hasher.verify("secret".toCharArray(), engineer.getPasswordHash()));
        assertEquals(1, service.findUsers("ADA", null, null).size());
        assertEquals(1, service.findUsers("EXAMPLE.COM", UserRole.EMPLOYEE, AccountStatus.BLOCKED).size());
        assertTrue(service.findUsers("Grace", UserRole.CYBERSECURITY_ENGINEER, null).isEmpty());
    }

    @Test
    void rejectsInvalidCreationAndDuplicateEmailWithoutSaving() {
        assertThrows(IllegalArgumentException.class, () -> service.createUser(
                "Ada", "ada@example.com", "secret".toCharArray(), UserRole.EMPLOYEE, AccountStatus.ACTIVE));
        assertThrows(IllegalArgumentException.class, () -> service.createUser(
                "Ada Lovelace", "invalid", "secret".toCharArray(), UserRole.EMPLOYEE, AccountStatus.ACTIVE));
        assertThrows(IllegalArgumentException.class, () -> service.createUser(
                "Ada Lovelace", "ada@example.com", new char[0], UserRole.EMPLOYEE, AccountStatus.ACTIVE));
        assertThrows(IllegalArgumentException.class, () -> service.createUser(
                "Ada Lovelace", "ada@example.com", "secret".toCharArray(), null, AccountStatus.ACTIVE));
        assertTrue(repository.findAll().isEmpty());

        service.createUser("Ada Lovelace", "ada@example.com", "secret".toCharArray(),
                UserRole.EMPLOYEE, AccountStatus.ACTIVE);
        assertThrows(IllegalArgumentException.class, () -> service.createUser(
                "Other Person", "ADA@EXAMPLE.COM", "secret".toCharArray(), UserRole.EMPLOYEE, AccountStatus.ACTIVE));
        assertEquals(1, repository.findAll().size());
    }

    @Test
    void updatesDetailsAndKeepsPasswordWhenBlank() {
        User user = service.createUser("Ada Lovelace", "ada@example.com", "original".toCharArray(),
                UserRole.EMPLOYEE, AccountStatus.ACTIVE);
        String originalHash = user.getPasswordHash();

        service.updateUser(user, "Ada Byron", "ada.byron@example.com", new char[0],
                UserRole.CYBERSECURITY_ENGINEER, AccountStatus.BLOCKED);
        assertEquals("Ada Byron", user.getFullName());
        assertEquals(originalHash, user.getPasswordHash());
        assertTrue(repository.findByEmail("ada@example.com").isEmpty());
        assertEquals(user.getId(), repository.findByEmail("ada.byron@example.com").orElseThrow().getId());

        service.updateUser(user, "Ada Byron", "ada.byron@example.com", "changed".toCharArray(),
                UserRole.CYBERSECURITY_ENGINEER, AccountStatus.BLOCKED);
        assertTrue(hasher.verify("changed".toCharArray(), user.getPasswordHash()));
    }

    @Test
    void rejectsDuplicateUpdateAndDeletesUser() {
        User ada = service.createUser("Ada Lovelace", "ada@example.com", "secret".toCharArray(),
                UserRole.EMPLOYEE, AccountStatus.ACTIVE);
        service.createUser("Grace Hopper", "grace@example.com", "secret".toCharArray(),
                UserRole.EMPLOYEE, AccountStatus.ACTIVE);

        assertThrows(IllegalArgumentException.class, () -> service.updateUser(ada,
                "Ada Byron", "GRACE@example.com", new char[0], UserRole.EMPLOYEE, AccountStatus.ACTIVE));
        assertEquals("ada@example.com", ada.getEmail());
        assertTrue(service.deleteUser(ada));
        assertFalse(service.deleteUser(ada));
        assertTrue(repository.findByEmail("ada@example.com").isEmpty());
    }

    @Test
    void deletesAccountWithRelatedHistoryWithoutDeletingThatHistory() {
        User analyst = service.createUser("Test Analyst", "analyst@example.com", "secret".toCharArray(),
                UserRole.CYBERSECURITY_ANALYST, AccountStatus.DISABLED);
        JpaLoginAttemptRepository attempts = new JpaLoginAttemptRepository(database.work());
        attempts.save(new LoginAttempt(analyst, NOW, LoginResult.ACCOUNT_BLOCKED, null, null));

        assertTrue(service.deleteUser(analyst));
        assertFalse(service.deleteUser(analyst));
        assertTrue(service.findUsers("", null, null).isEmpty());
        assertTrue(repository.findByEmail("analyst@example.com").isEmpty());

        User deleted = repository.findById(analyst.getId()).orElseThrow();
        assertEquals("Deleted User", deleted.getFullName());
        assertEquals(AccountStatus.DISABLED, deleted.getAccountStatus());
        assertEquals(NOW, deleted.getDeletedAt());
        assertFalse(hasher.verify("secret".toCharArray(), deleted.getPasswordHash()));
        assertEquals(1, attempts.findAll().size());
        assertEquals(analyst.getId(), attempts.findAll().getFirst().getUser().getId());
    }
}
