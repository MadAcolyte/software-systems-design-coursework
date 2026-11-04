package phishing_simulation.com.phishing_simulation_system.service.auth;

import phishing_simulation.com.phishing_simulation_system.domain.identity.AccountStatus;
import phishing_simulation.com.phishing_simulation_system.domain.identity.User;
import phishing_simulation.com.phishing_simulation_system.domain.identity.UserRole;
import phishing_simulation.com.phishing_simulation_system.domain.repository.UserRepository;

import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Account management rules shared independently of the JavaFX screen.
 */
public class UserManagementService {
    private final UserRepository users;
    private final PasswordHasher passwords;
    private final Clock clock;
    private phishing_simulation.com.phishing_simulation_system.domain.identity.Organization organization;

    public UserManagementService(UserRepository users, PasswordHasher passwords, Clock clock,
                                 phishing_simulation.com.phishing_simulation_system.domain.identity.Organization organization) {
        this(users, passwords, clock);
        this.organization = Objects.requireNonNull(organization);
    }

    public UserManagementService(UserRepository users, PasswordHasher passwords, Clock clock) {
        this.users = Objects.requireNonNull(users, "User repository is required");
        this.passwords = Objects.requireNonNull(passwords, "Password hasher is required");
        this.clock = Objects.requireNonNull(clock, "Clock is required");
    }

    private static String[] requireFullName(String fullName) {
        String[] parts;
        if (fullName == null) {
            parts = new String[0];
        } else {
            parts = fullName.strip().split("\\s+", 2);
        }
        if (parts.length < 2 || parts[0].isBlank() || parts[1].isBlank()) {
            throw new IllegalArgumentException("Enter a first and last name.");
        }
        return parts;
    }

    private static String requireEmail(String email) {
        String value = email == null ? "" : email.strip();
        if (!value.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) {
            throw new IllegalArgumentException("Enter a valid email address.");
        }
        return value;
    }

    private static void requireSelections(UserRole role, AccountStatus status) {
        if (role == null || status == null) {
            throw new IllegalArgumentException("Select a role and account status.");
        }
    }

    public List<User> findUsers(String search, UserRole role, AccountStatus status) {
        String query = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        return users.findAll().stream()
                .filter(user -> organization != null && organization.sameIdentityAs(user.getOrganization()))
                .filter(user -> user.getDeletedAt() == null)
                .filter(user -> query.isEmpty()
                        || user.getFullName().toLowerCase(Locale.ROOT).contains(query)
                        || user.getEmail().toLowerCase(Locale.ROOT).contains(query))
                .filter(user -> role == null || user.getUserRole() == role)
                .filter(user -> status == null || user.getAccountStatus() == status)
                .toList();
    }

    public User createUser(String fullName, String email, char[] password, UserRole role, AccountStatus status) {
        String[] nameParts = requireFullName(fullName);
        String validEmail = requireEmail(email);
        requireSelections(role, status);
        if (password == null || password.length == 0) {
            throw new IllegalArgumentException("Password is required.");
        }
        requireAvailableEmail(validEmail, null);

        User user = new User(nameParts[0], nameParts[1], validEmail,
                passwords.hash(password), role, clock.instant(), status);
        user.assignOrganization(Objects.requireNonNull(organization, "Organization is required"));
        if (status == AccountStatus.ACTIVE) {
            user.verifyEmail(clock.instant());
        }
        users.save(user);
        return user;
    }

    public void updateUser(User user, String fullName, String email, char[] password, UserRole role, AccountStatus status) {
        if (user == null) {
            throw new IllegalArgumentException("Select a user to update.");
        }
        requireOwned(user);
        if (user.getDeletedAt() != null) {
            throw new IllegalArgumentException("A deleted account cannot be updated.");
        }
        String[] nameParts = requireFullName(fullName);
        String validEmail = requireEmail(email);
        requireSelections(role, status);
        requireAvailableEmail(validEmail, user);

        String passwordHash = password == null || password.length == 0 ? null : passwords.hash(password);
        String previousEmail = user.getEmail();
        user.updateDetails(nameParts[0], nameParts[1], validEmail, passwordHash, role, status);
        if (status == AccountStatus.ACTIVE && user.getEmailVerifiedAt() == null) {
            user.verifyEmail(clock.instant());
        }
        users.update(previousEmail, user);
    }

    public boolean deleteUser(User user) {
        Objects.requireNonNull(user, "User is required");
        requireOwned(user);
        if (user.getId() == null) {
            return false;
        }
        User stored = users.findById(user.getId()).orElse(null);
        if (stored == null || stored.getDeletedAt() != null) {
            return false;
        }
        requireOwned(stored);
        stored.deleteAccount(clock.instant());
        users.save(stored);
        return true;
    }

    private void requireOwned(User user) {
        Objects.requireNonNull(organization, "Organization is required").requireSame(user.getOrganization());
    }

    private void requireAvailableEmail(String email, User currentUser) {
        if (users.findAll().stream().filter(existing -> organization != null && organization.sameIdentityAs(existing.getOrganization()))
                .filter(existing -> existing.getEmail().equalsIgnoreCase(email.strip()))
                .anyMatch(existing -> currentUser == null || !existing.sameIdentityAs(currentUser))) {
            throw new IllegalArgumentException("Email is already in use.");
        }
    }
}
