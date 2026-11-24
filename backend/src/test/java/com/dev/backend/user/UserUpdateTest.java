package com.dev.backend.user;

import com.dev.backend.auth.PasswordHasher;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.organization.Organization;
import com.dev.backend.repository.UserRepo;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserUpdateTest {
    private final UserRepo users = mock(UserRepo.class);
    private final EntityManager entities = mock(EntityManager.class);
    private final UserController controller = new UserController(users, entities);
    private final Organization org = new Organization(1L);
    private final User actor = new User(1L, "Eng", "Ineer", "eng@example.com", null, null, null,
            UserRole.CYBERSECURITY_ENGINEER, org);

    private User target(UserRole role) {
        return new User(5L, "Old", "Name", "old@example.com", "old-hash", null, Instant.now(), role, org);
    }

    @Test
    void updatesProfileRoleAndPassword() {
        User target = target(UserRole.EMPLOYEE);
        when(users.findByIdAndOrganization_Id(5L, 1L)).thenReturn(Optional.of(target));
        UserController.ProfileEdit edit = new UserController.ProfileEdit(
                "New", "Name", "new@example.com", UserRole.CYBERSECURITY_ANALYST, "newpass");

        UserResponse result = controller.updateUser(5L, edit, actor);

        assertEquals("New", result.name());
        assertEquals("new@example.com", result.email());
        assertEquals(UserRole.CYBERSECURITY_ANALYST, result.role());
        assertTrue(new PasswordHasher().verify("newpass".toCharArray(), target.getPasswordHash()));
    }

    @Test
    void keepsCurrentPasswordWhenBlank() {
        User target = target(UserRole.EMPLOYEE);
        when(users.findByIdAndOrganization_Id(5L, 1L)).thenReturn(Optional.of(target));
        UserController.ProfileEdit edit = new UserController.ProfileEdit(
                "N", "N", "e@example.com", null, "   ");

        controller.updateUser(5L, edit, actor);

        assertEquals("old-hash", target.getPasswordHash());
    }

    @Test
    void blocksDemotingTheLastEngineer() {
        User target = target(UserRole.CYBERSECURITY_ENGINEER);
        when(users.findByIdAndOrganization_Id(5L, 1L)).thenReturn(Optional.of(target));
        when(users.countByOrganization_IdAndRole(1L, UserRole.CYBERSECURITY_ENGINEER)).thenReturn(1L);
        UserController.ProfileEdit edit = new UserController.ProfileEdit(
                "N", "N", "e@example.com", UserRole.EMPLOYEE, null);

        assertThrows(InvalidInputException.class, () -> controller.updateUser(5L, edit, actor));
        assertEquals(UserRole.CYBERSECURITY_ENGINEER, target.getRole());
    }

    @Test
    void allowsDemotingAnEngineerWhenOthersRemain() {
        User target = target(UserRole.CYBERSECURITY_ENGINEER);
        when(users.findByIdAndOrganization_Id(5L, 1L)).thenReturn(Optional.of(target));
        when(users.countByOrganization_IdAndRole(1L, UserRole.CYBERSECURITY_ENGINEER)).thenReturn(2L);
        UserController.ProfileEdit edit = new UserController.ProfileEdit(
                "N", "N", "e@example.com", UserRole.EMPLOYEE, null);

        UserResponse result = controller.updateUser(5L, edit, actor);

        assertEquals(UserRole.EMPLOYEE, result.role());
    }

    @Test
    void blocksDeletingTheLastEngineer() {
        User target = target(UserRole.CYBERSECURITY_ENGINEER);
        when(users.findByIdAndOrganization_Id(5L, 1L)).thenReturn(Optional.of(target));
        when(users.countByOrganization_IdAndRole(1L, UserRole.CYBERSECURITY_ENGINEER)).thenReturn(1L);

        assertThrows(InvalidInputException.class, () -> controller.deleteUser(5L, actor));
        verify(users, never()).delete(any());
    }

    @Test
    void deletesAnEngineerWhenOthersRemain() {
        User target = target(UserRole.CYBERSECURITY_ENGINEER);
        when(users.findByIdAndOrganization_Id(5L, 1L)).thenReturn(Optional.of(target));
        when(users.countByOrganization_IdAndRole(1L, UserRole.CYBERSECURITY_ENGINEER)).thenReturn(2L);

        controller.deleteUser(5L, actor);

        verify(users).delete(target);
    }
}
