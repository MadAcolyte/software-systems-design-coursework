package com.dev.backend.user;

import com.dev.backend.auth.PasswordHasher;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.error.NotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

/**
 * User administration inside the actor's organization. Every lookup is scoped to the actor's
 * organization, so users of another organization are reported as not found. Users are deactivated,
 * never deleted. Also owns the rule that an organization always keeps at least one active engineer.
 */
@Service
public class UserService {
    private final UserRepo users;
    private final PasswordHasher passwordHasher = new PasswordHasher();
    private final Clock clock;

    @Autowired
    public UserService(UserRepo users) {
        this(users, Clock.systemUTC());
    }

    UserService(UserRepo users, Clock clock) {
        this.users = users;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<User> usersOf(User actor) {
        return users.findAllByOrganization_IdAndDeactivatedAtIsNull(actor.requireOrganizationId());
    }

    /** Deactivated users are treated as gone: they are not found and cannot be edited. */
    @Transactional(readOnly = true)
    public User find(Long id, User actor) {
        return users.findByIdAndOrganization_IdAndDeactivatedAtIsNull(id, actor.requireOrganizationId())
                .orElseThrow(() -> new NotFoundException("User not found"));
    }

    /** Creates the user in the actor's organization; the database sequence assigns the ID. */
    @Transactional
    public User create(NewUser request, User actor) {
        actor.requireOrganizationId();
        if (request.role() == null) {
            throw new InvalidInputException("Role is required");
        }
        if (isBlank(request.password())) {
            throw new InvalidInputException("Password is required");
        }
        User user = new User(null, request.name(), request.surname(), request.email(),
                hash(request.password()), null, clock.instant(), request.role(), actor.getOrganization());
        return users.save(user);
    }

    @Transactional
    public User update(Long id, ProfileEdit edit, User actor) {
        User user = find(id, actor);
        user.setName(edit.name());
        user.setSurname(edit.surname());
        user.setEmail(edit.email());
        changeRole(user, edit.role());
        if (!isBlank(edit.password())) {
            user.setPasswordHash(hash(edit.password()));
        }
        return user;
    }

    /**
     * Removes the user's access instead of deleting the row: campaigns, results and trainings refer to
     * the user, and a deleted row would either be refused by the database or erase that history.
     */
    @Transactional
    public User deactivate(Long id, User actor) {
        User user = find(id, actor);
        requireAnotherEngineer(user);
        user.deactivate(clock.instant());
        return user;
    }

    private void changeRole(User user, UserRole newRole) {
        if (newRole == null || newRole == user.getRole()) {
            return;
        }
        requireAnotherEngineer(user);
        user.setRole(newRole);
    }

    /** Losing the organization's last active engineer, by demotion or deactivation, would lock out user management. */
    private void requireAnotherEngineer(User user) {
        if (user.getRole() != UserRole.CYBERSECURITY_ENGINEER) {
            return;
        }
        long engineers = users.countByOrganization_IdAndRoleAndDeactivatedAtIsNull(user.requireOrganizationId(),
                UserRole.CYBERSECURITY_ENGINEER);
        if (engineers <= 1) {
            throw new InvalidInputException("The organization must keep at least one engineer");
        }
    }

    private String hash(String password) {
        return passwordHasher.hash(password.toCharArray());
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
