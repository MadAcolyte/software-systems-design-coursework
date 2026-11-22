package com.dev.backend.user;

import com.dev.backend.error.ConflictException;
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

    public record NewUser(Long id, String name, String surname, String email, String passwordHash, UserRole role) {
        @Override
        public String toString() {
            return "NewUser[id=" + id + "]";
        }
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public UserResponse createUser(@RequestBody NewUser request, @AuthenticationPrincipal User actor) {
        actor.requireOrganizationId();
        if (request.id() == null || request.role() == null) {
            throw new InvalidInputException("User ID and role are required");
        }
        if (users.existsById(request.id())) {
            throw new ConflictException("User ID unavailable");
        }
        User user = new User(request.id(), request.name(), request.surname(), request.email(),
                request.passwordHash(), null, Instant.now(), request.role(), actor.getOrganization());
        entities.persist(user);
        return UserResponse.from(user);
    }

    public record ProfileEdit(String name, String surname, String email) {}

    @PutMapping("/users/{id}")
    @Transactional
    public UserResponse updateUser(@PathVariable("id") Long id, @RequestBody ProfileEdit edit,
                                   @AuthenticationPrincipal User actor) {
        User user = findUser(id, actor);
        user.setName(edit.name());
        user.setSurname(edit.surname());
        user.setEmail(edit.email());
        return UserResponse.from(user);
    }

    @DeleteMapping("/users/{id}")
    @Transactional
    public UserResponse deleteUser(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        User user = findUser(id, actor);
        users.delete(user);
        return UserResponse.from(user);
    }
}
