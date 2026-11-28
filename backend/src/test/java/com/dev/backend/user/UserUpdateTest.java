package com.dev.backend.user;

import com.dev.backend.auth.PasswordHasher;
import com.dev.backend.error.InvalidInputException;
import com.dev.backend.organization.Organization;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserUpdateTest {
    private final UserRepo users = mock(UserRepo.class);
    private final UserService service = new UserService(users);
    private final Organization org = new Organization(1L);
    private final User actor = new User(1L, "Eng", "Ineer", "eng@example.com", null, null, null,
            UserRole.CYBERSECURITY_ENGINEER, org);

    private User target(UserRole role) {
        return new User(5L, "Old", "Name", "old@example.com", "old-hash", null, Instant.now(), role, org);
    }

    @Test
    void updatesProfileRoleAndPassword() {
        User target = target(UserRole.EMPLOYEE);
        when(users.findByIdAndOrganization_IdAndDeactivatedAtIsNull(5L, 1L)).thenReturn(Optional.of(target));
        ProfileEdit edit = new ProfileEdit(
                "New", "Name", "new@example.com", UserRole.CYBERSECURITY_ANALYST, "newpass");

        User result = service.update(5L, edit, actor);

        assertEquals("New", result.getName());
        assertEquals("new@example.com", result.getEmail());
        assertEquals(UserRole.CYBERSECURITY_ANALYST, result.getRole());
        assertTrue(new PasswordHasher().verify("newpass".toCharArray(), target.getPasswordHash()));
    }

    @Test
    void keepsCurrentPasswordWhenBlank() {
        User target = target(UserRole.EMPLOYEE);
        when(users.findByIdAndOrganization_IdAndDeactivatedAtIsNull(5L, 1L)).thenReturn(Optional.of(target));
        ProfileEdit edit = new ProfileEdit(
                "N", "N", "e@example.com", null, "   ");

        service.update(5L, edit, actor);

        assertEquals("old-hash", target.getPasswordHash());
    }

    @Test
    void blocksDemotingTheLastEngineer() {
        User target = target(UserRole.CYBERSECURITY_ENGINEER);
        when(users.findByIdAndOrganization_IdAndDeactivatedAtIsNull(5L, 1L)).thenReturn(Optional.of(target));
        when(users.countByOrganization_IdAndRoleAndDeactivatedAtIsNull(1L, UserRole.CYBERSECURITY_ENGINEER)).thenReturn(1L);
        ProfileEdit edit = new ProfileEdit(
                "N", "N", "e@example.com", UserRole.EMPLOYEE, null);

        assertThrows(InvalidInputException.class, () -> service.update(5L, edit, actor));
        assertEquals(UserRole.CYBERSECURITY_ENGINEER, target.getRole());
    }

    @Test
    void allowsDemotingAnEngineerWhenOthersRemain() {
        User target = target(UserRole.CYBERSECURITY_ENGINEER);
        when(users.findByIdAndOrganization_IdAndDeactivatedAtIsNull(5L, 1L)).thenReturn(Optional.of(target));
        when(users.countByOrganization_IdAndRoleAndDeactivatedAtIsNull(1L, UserRole.CYBERSECURITY_ENGINEER)).thenReturn(2L);
        ProfileEdit edit = new ProfileEdit(
                "N", "N", "e@example.com", UserRole.EMPLOYEE, null);

        User result = service.update(5L, edit, actor);

        assertEquals(UserRole.EMPLOYEE, result.getRole());
    }

    @Test
    void blocksDeactivatingTheLastEngineer() {
        User target = target(UserRole.CYBERSECURITY_ENGINEER);
        when(users.findByIdAndOrganization_IdAndDeactivatedAtIsNull(5L, 1L)).thenReturn(Optional.of(target));
        when(users.countByOrganization_IdAndRoleAndDeactivatedAtIsNull(1L, UserRole.CYBERSECURITY_ENGINEER)).thenReturn(1L);

        assertThrows(InvalidInputException.class, () -> service.deactivate(5L, actor));
        assertTrue(target.isActive());
    }

    @Test
    void deactivatesAnEngineerWhenOthersRemainWithoutDeletingTheRow() {
        User target = target(UserRole.CYBERSECURITY_ENGINEER);
        when(users.findByIdAndOrganization_IdAndDeactivatedAtIsNull(5L, 1L)).thenReturn(Optional.of(target));
        when(users.countByOrganization_IdAndRoleAndDeactivatedAtIsNull(1L, UserRole.CYBERSECURITY_ENGINEER)).thenReturn(2L);

        service.deactivate(5L, actor);

        assertFalse(target.isActive());
        assertNotNull(target.getDeactivatedAt());
        verify(users, never()).delete(any());
    }
}
