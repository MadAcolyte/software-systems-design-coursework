package phishing_simulation.com.phishing_simulation_system.domain.identity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
@Entity
@Table(uniqueConstraints = @UniqueConstraint(name = "uq_user_org_email", columnNames = {"organization_id", "email"}))
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private String surname;
    @Column(nullable = false)
    private String email;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Organization organization;
    @Column(unique = true, updatable = false)
    private String seedKey;

    private String passwordHash;
    private Instant lastLoginAt;
    private Instant createdAt;
    private Instant emailVerifiedAt;
    private Instant deletedAt;
    @Enumerated(EnumType.STRING)
    private UserRole userRole;
    @Enumerated(EnumType.STRING)
    private AccountStatus accountStatus;

    public User(String name, String surname, String email, String passwordHash,
                UserRole userRole, Instant createdAt, AccountStatus accountStatus) {
        this.name = requireText(name, "Name");
        this.surname = requireText(surname, "Surname");
        this.email = requireText(email, "Email").toLowerCase(Locale.ROOT);
        this.passwordHash = requireText(passwordHash, "Password hash");
        this.userRole = Objects.requireNonNull(userRole, "User role is required");
        this.createdAt = Objects.requireNonNull(createdAt, "Creation time is required");
        this.accountStatus = accountStatus;
    }

    public void assignOrganization(Organization organization) {
        Objects.requireNonNull(organization, "Organization is required");
        if (this.organization != null) this.organization.requireSame(organization);
        this.organization = organization;
    }
    public void setEmail(String email) { this.email = requireText(email, "Email").toLowerCase(Locale.ROOT); }
    @PrePersist @PreUpdate
    private void validateOwnership() {
        Objects.requireNonNull(organization, "Organization is required");
        setEmail(email);
    }
    public User(Organization organization, String name, String surname, String email, String passwordHash,
                UserRole role, Instant createdAt, AccountStatus status) {
        this(name, surname, email, passwordHash, role, createdAt, status);
        assignOrganization(organization);
    }

    public String getFullName() { return name + " " + surname; }

    /** Updates editable account details while keeping identity and history intact. */
    public void updateDetails(String name, String surname, String email, String passwordHash,
                              UserRole userRole, AccountStatus accountStatus) {
        String newName = requireText(name, "Name");
        String newSurname = requireText(surname, "Surname");
        String newEmail = requireText(email, "Email").toLowerCase(Locale.ROOT);
        UserRole newRole = Objects.requireNonNull(userRole, "User role is required");
        AccountStatus newStatus = Objects.requireNonNull(accountStatus, "Account status is required");
        boolean emailChanged = !this.email.equals(newEmail);

        this.name = newName;
        this.surname = newSurname;
        this.email = newEmail;
        if (passwordHash != null) {
            this.passwordHash = requireText(passwordHash, "Password hash");
        }
        this.userRole = newRole;
        if (emailChanged) {
            this.emailVerifiedAt = null;
        }
        this.accountStatus = newStatus;
    }

    // Keep the positive domain predicate for callers.
    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    public boolean canLogin() {
        return accountStatus.allowsLogin() && emailVerifiedAt != null;
    }

    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public void blockAccount() { accountStatus = AccountStatus.BLOCKED; }
    public void disableAccount() { accountStatus = AccountStatus.DISABLED; }
    public void deleteAccount(Instant time) {
        if (id == null || deletedAt != null) {
            throw new IllegalStateException("Only an existing account can be deleted once");
        }
        deletedAt = Objects.requireNonNull(time, "Deletion time is required");
        accountStatus = AccountStatus.DISABLED;
        name = "Deleted";
        surname = "User";
        email = "deleted-user-" + id + "-" + UUID.randomUUID() + "@deleted.invalid";
        passwordHash = "deleted";
        emailVerifiedAt = null;
        lastLoginAt = null;
    }
    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public void unblockAccount() { reactivate(AccountStatus.BLOCKED); }
    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public void enableAccount() { reactivate(AccountStatus.DISABLED); }

    private void reactivate(AccountStatus requiredStatus) {
        AccountStatus restored = emailVerifiedAt == null
                ? AccountStatus.PENDING_VERIFICATION : AccountStatus.ACTIVE;
        if (accountStatus == restored) {
            return;
        }
        if (accountStatus != requiredStatus) {
            throw new IllegalStateException("Account must be " + requiredStatus);
        }
        accountStatus = restored;
    }

    // Retained as a domain operation for integrations that are not wired into the UI yet.
    @SuppressWarnings("unused")
    public void verifyEmail() { verifyEmail(Instant.now()); }

    public void verifyEmail(Instant time) {
        requireTime(time);
        if (emailVerifiedAt == null) {
            emailVerifiedAt = time;
        }
        if (accountStatus == AccountStatus.PENDING_VERIFICATION) {
            accountStatus = AccountStatus.ACTIVE;
        }
    }

    public void recordLogin(Instant time) {
        requireTime(time);
        if (!canLogin()) {
            throw new IllegalStateException("Account cannot log in");
        }
        if (time.isBefore(emailVerifiedAt) || lastLoginAt != null && time.isBefore(lastLoginAt)) {
            throw new IllegalArgumentException("Login time cannot move backwards");
        }
        lastLoginAt = time;
    }

    public boolean sameIdentityAs(User other) {
        return other != null && (this == other || id != null && id.equals(other.getId()));
    }

    private void requireTime(Instant time) {
        Objects.requireNonNull(time, "Time is required");
        if (time.isBefore(createdAt)) {
            throw new IllegalArgumentException("Time precedes account creation");
        }
    }

    private static String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " is required");
        }
        return value.strip();
    }
}
