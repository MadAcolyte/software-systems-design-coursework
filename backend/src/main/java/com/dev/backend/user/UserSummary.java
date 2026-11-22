package com.dev.backend.user;

/** The public identity of a person, as shown inside campaigns. */
public record UserSummary(Long id, String name, String surname, String email, UserRole role) {
    public static UserSummary from(User user) {
        return new UserSummary(user.getId(), user.getName(), user.getSurname(), user.getEmail(), user.getRole());
    }
}
