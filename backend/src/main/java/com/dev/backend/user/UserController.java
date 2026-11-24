package com.dev.backend.user;

import com.dev.backend.auth.PasswordHasher;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.error.NotFoundException;
import com.dev.backend.repository.UserRepo;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

@RestController
@PreAuthorize("hasAuthority('CYBERSECURITY_ENGINEER')")
public class UserController {
    private final UserRepo users;
    private final EntityManager entities;
    private final PasswordHasher passwordHasher = new PasswordHasher();

    public UserController(UserRepo users, EntityManager entities) {
        this.users = users;
        this.entities = entities;
    }

    @GetMapping("/users")
    public List<UserResponse> getAllUsers(@AuthenticationPrincipal User actor) {
        return users.findAllByOrganization_Id(actor.requireOrganizationId()).stream()
                .map(UserResponse::from).toList();
    }

    public record DirectoryEntry(Long id, String name, String surname, String email, UserRole role) {}

    @GetMapping("/users/directory")
    @PreAuthorize("hasAuthority('CYBERSECURITY_MANAGER')")
    public List<DirectoryEntry> directory(@AuthenticationPrincipal User actor) {
        return users.findAllByOrganization_Id(actor.requireOrganizationId()).stream()
                .map(user -> new DirectoryEntry(user.getId(), user.getName(), user.getSurname(), user.getEmail(), user.getRole()))
                .toList();
    }

    @GetMapping("/users/{id}")
    public UserResponse getUserById(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        return UserResponse.from(findUser(id, actor));
    }

    private User findUser(Long id, User actor) {
        return users.findByIdAndOrganization_Id(id, actor.requireOrganizationId())
                .orElseThrow(() -> new NotFoundException("User not found"));
    }

    /**
     * The desktop sends a plain password; the server hashes it so the created user can sign in.
     * The ID is assigned by the server, not supplied by the client.
     */
    public record NewUser(String name, String surname, String email, String password, UserRole role) {
        @Override
        public String toString() {
            return "NewUser[email=" + email + "]";
        }
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public UserResponse createUser(@RequestBody NewUser request, @AuthenticationPrincipal User actor) {
        actor.requireOrganizationId();
        if (request.role() == null) {
            throw new InvalidInputException("Role is required");
        }
        if (request.password() == null || request.password().isBlank()) {
            throw new InvalidInputException("Password is required");
        }
        String passwordHash = passwordHasher.hash(request.password().toCharArray());
        User user = new User(nextUserId(), request.name(), request.surname(), request.email(),
                passwordHash, null, Instant.now(), request.role(), actor.getOrganization());
        entities.persist(user);
        return UserResponse.from(user);
    }

    private long nextUserId() {
        return entities.createQuery("select coalesce(max(u.id), 0) from User u", Long.class)
                .getSingleResult() + 1;
    }

    /** Role and password are optional: a null/blank value leaves the current one unchanged. */
    public record ProfileEdit(String name, String surname, String email, UserRole role, String password) {}

    @PutMapping("/users/{id}")
    @Transactional
    public UserResponse updateUser(@PathVariable("id") Long id, @RequestBody ProfileEdit edit,
                                   @AuthenticationPrincipal User actor) {
        User user = findUser(id, actor);
        user.setName(edit.name());
        user.setSurname(edit.surname());
        user.setEmail(edit.email());
        applyRoleChange(user, edit.role());
        if (edit.password() != null && !edit.password().isBlank()) {
            user.setPasswordHash(passwordHasher.hash(edit.password().toCharArray()));
        }
        return UserResponse.from(user);
    }

    /** Guards against demoting the organization's last engineer, which would lock out user management. */
    private void applyRoleChange(User user, UserRole newRole) {
        if (newRole == null || newRole == user.getRole()) {
            return;
        }
        if (user.getRole() == UserRole.CYBERSECURITY_ENGINEER
                && users.countByOrganization_IdAndRole(user.requireOrganizationId(),
                        UserRole.CYBERSECURITY_ENGINEER) <= 1) {
            throw new InvalidInputException("The organization must keep at least one engineer");
        }
        user.setRole(newRole);
    }

    @DeleteMapping("/users/{id}")
    @Transactional
    public UserResponse deleteUser(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        User user = findUser(id, actor);
        users.delete(user);
        return UserResponse.from(user);
    }
}
