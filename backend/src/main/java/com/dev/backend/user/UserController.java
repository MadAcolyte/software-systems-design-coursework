package com.dev.backend.user;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** HTTP mapping for user administration; the rules live in {@link UserService}. */
@RestController
@PreAuthorize("hasAuthority('CYBERSECURITY_ENGINEER')")
public class UserController {
    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/users")
    public List<UserResponse> getAllUsers(@AuthenticationPrincipal User actor) {
        return userService.usersOf(actor).stream().map(UserResponse::from).toList();
    }

    @GetMapping("/users/directory")
    @PreAuthorize("hasAuthority('CYBERSECURITY_MANAGER')")
    public List<UserSummary> directory(@AuthenticationPrincipal User actor) {
        return userService.usersOf(actor).stream().map(UserSummary::from).toList();
    }

    @GetMapping("/users/{id}")
    public UserResponse getUserById(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        return UserResponse.from(userService.find(id, actor));
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse createUser(@RequestBody NewUser request, @AuthenticationPrincipal User actor) {
        return UserResponse.from(userService.create(request, actor));
    }

    @PutMapping("/users/{id}")
    public UserResponse updateUser(@PathVariable("id") Long id, @RequestBody ProfileEdit edit,
                                   @AuthenticationPrincipal User actor) {
        return UserResponse.from(userService.update(id, edit, actor));
    }

    /** Kept as DELETE so existing clients work; the user is deactivated, not removed. */
    @DeleteMapping("/users/{id}")
    public UserResponse deactivateUser(@PathVariable("id") Long id, @AuthenticationPrincipal User actor) {
        return UserResponse.from(userService.deactivate(id, actor));
    }
}
